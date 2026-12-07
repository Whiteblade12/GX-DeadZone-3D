package com.godex.gxfps;

import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * GX DeadZone v8 - "BHARAT": a 2x2 km battle royale map shaped like India (cities, food stalls, monuments).
 * Reads the offline layout (assets/map/bharat_layout.json + bharat_h.bin) and instantiates every
 * building (houses, apartments, school, warehouses, hangars, barracks, prison, container yards),
 * bridges, compound walls, forests, rocks, loot and vehicles onto the streamed heightfield.
 */
public final class BigMap {

    private BigMap() {}

    public static final float SIZE = 4000f;

    public static final class Poi {
        public String name, kind;
        public float x, z, r, y;
        // v8 BHARAT: state + famous street food (eat at the stall = heal + buff)
        public String state = "", food = "", foodHi = "";
        public int foodHp = 30, buff = 1;
    }

    /** v8: text drawn on the full map (BHARAT, seas, regions). */
    public static final class Label {
        public String text;
        public float x, z;
        public int size;
    }

    /** v8: street-food stall instance {x,y,z,yaw} bound to its city. */
    public static final class Stall {
        public float x, y, z, yaw;
        public Poi poi;
    }

    /** Island metadata shared with the renderer & BR director. */
    public static final class Data {
        public final List<Poi> pois = new ArrayList<Poi>();
        public int chunks;                    // per side
        public float chunkSize;
        // per chunk index lists (by element centre)
        public int[][] cWalls, cSlabs, cStairs, cDecor, cRoofs;
        // per chunk instanced vegetation {x,y,z,scale}*n
        public float[][] cTreesBroad, cTreesPine, cRocks, cTreesPalm;   // v8: coconut palms
        // per chunk far proxy boxes (11-float vertices)
        public float[][] cProxy;
        public final List<float[]> buildings = new ArrayList<float[]>(); // {type,x,z,rot,baseY,w,d,tier}
        public final List<float[]> lootSpots = new ArrayList<float[]>(); // {x,y,z,tier}
        public final List<float[]> roads = new ArrayList<float[]>();     // minimap polylines (flattened xz pairs)
        // v8 BHARAT
        public String mapName = "BHARAT";
        public final List<Label> labels = new ArrayList<Label>();
        public final List<Stall> stalls = new ArrayList<Stall>();
        public final List<float[]> monuments = new ArrayList<float[]>(); // {decoId, x, z, radius}
        public final List<String> monumentNames = new ArrayList<String>();
    }
    private static JSONArray LMS = null;

    private static final List<float[]> LOOT = new ArrayList<float[]>();

    // ------------------------------------------------------------------ public entry
    public static Level.MapDef build(AssetManager am, Terrain t) throws Exception {
        String js = new String(GxAssets.readAll(am, "map/bharat_layout.json"), "UTF-8");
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
            p.state = o.optString("state", "");
            p.food = o.optString("food", "");
            p.foodHi = o.optString("foodHi", "");
            p.foodHp = o.optInt("hp", 30);
            p.buff = o.optInt("buff", 1);
            d.pois.add(p);
        }
        d.mapName = L.optString("name", "BHARAT");
        JSONArray lb = L.optJSONArray("labels");
        if (lb != null) for (int i = 0; i < lb.length(); i++) {
            JSONObject o = lb.getJSONObject(i);
            Label l = new Label();
            l.text = o.getString("text"); l.x = (float) o.getDouble("x"); l.z = (float) o.getDouble("z"); l.size = o.optInt("size", 1);
            d.labels.add(l);
        }
        LMS = L.optJSONArray("landmarks");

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
            Level.EnvProp p = new Level.EnvProp(1, x, t.height(x, z) - 0.25f * s, z, GameState.ROCK_R * s);   // v9: matches the visual boulder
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

        // v7: Bhoot Bangla haunted mansion + graveyard (before loot roll so its rooms get tier-2 loot)
        addHauntedHouse(m, d, t, rng);
        // v8: Indian monuments (Taj Mahal, India Gate, Qutub Minar, Charminar, ...)
        addMonuments(m, d, t);

        // loot: every building interior spot gets a weighted roll (military & school = high tier)
        for (int i = 0; i < d.lootSpots.size(); i++) {
            float[] s = d.lootSpots.get(i);
            int tier = (int) s[3];
            // v7: much richer floor loot so every landing finds gear
            float chance = tier >= 2 ? 1.0f : (tier == 1 ? 0.95f : 0.86f);
            if (rng.nextFloat() > chance) continue;
            int pk = rollLoot(rng, tier);
            m.pickups.add(new float[]{pk, s[0], s[1], s[2]});
            if (rng.nextFloat() < 0.55f) m.pickups.add(new float[]{Level.PK_AMMO, s[0] + 0.9f, s[1], s[2] + 0.5f});
            if (rng.nextFloat() < 0.45f) m.pickups.add(new float[]{rollLoot(rng, tier), s[0] - 0.8f, s[1], s[2] - 0.6f});
            if (rng.nextFloat() < 0.30f) m.pickups.add(new float[]{Level.PK_COIN, s[0] + 0.4f, s[1], s[2] - 1.0f});
        }

        // spawns = POI centres (used by TDM/fallback logic)
        for (Poi p : d.pois) m.spawns.add(new float[]{p.x, t.height(p.x, p.z), p.z});
        m.playerX = d.pois.get(0).x; m.playerZ = d.pois.get(0).z; m.playerY = t.height(m.playerX, m.playerZ);
        m.playerYaw = 0f;

        try { addZiplines(m, d, t); } catch (Throwable ex) { CrashGuard.recovered("ziplines", ex); }
        partitionChunks(m, t);
        m.grid = new SpatialGrid(m, 8f);
        // v7 content that needs the broadphase for placement
        addKiosks(m, d, t);
        addFoodStalls(m, d, t);
        addStashes(m, d, t, new Random(9091L));
        addStreetLoot(m, d, t, new Random(5150L));
        addExtraVehicles(m, d, t, new Random(7777L));
        m.grid = new SpatialGrid(m, 8f);    // rebuilt: kiosks/landmarks added collision props
        {
            int[] cnt = new int[VehicleTypes.COUNT];
            StringBuilder sb = new StringBuilder();
            for (float[] v : m.vehicles) { int ty = VehicleTypes.clampType((int) v[0]); if (cnt[ty]++ == 0) sb.append(VehicleTypes.NAME[ty]).append('@').append((int) v[1]).append(',').append((int) v[2]).append(' '); }
            android.util.Log.i("GXV7", "vehicles=" + m.vehicles.size() + " kiosks=" + m.kiosks.size() + " stalls=" + d.stalls.size() + " monuments=" + d.monuments.size() + " stashes=" + m.stashes.size()
                    + " pickups=" + m.pickups.size() + " deco=" + m.deco.size() + " types=" + java.util.Arrays.toString(cnt));
            android.util.Log.i("GXV7", "first: " + sb);
            StringBuilder st = new StringBuilder();
            for (Stall s2 : d.stalls) st.append(s2.poi.name).append('@').append((int) s2.x).append(',').append((int) s2.z).append(' ');
            android.util.Log.i("GXV7", "stalls: " + st);
        }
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
            if (v < 76) return Level.PK_MP40;
            if (v < 84) return Level.PK_FRAG;
            if (v < 90) return Level.PK_COIN;
            return Level.PK_AMMO;
        }
        if (v < 18) return Level.PK_AMMO;
        if (v < 22) return Level.PK_COIN;
        if (v < 25) return r.nextBoolean() ? Level.PK_FRAG : Level.PK_SMOKE;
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
    private static int OVERRIDE_TEX = -1;

    private static void instantiate(Level.MapDef g, int type, float x, float z, int rot, float by, int variant, int tier, Random rng) {
        Level.MapDef loc = new Level.MapDef();
        Level.PENDING_DECOR.clear();
        Level.PENDING_ROOFS.clear();
        LOOT.clear();
        int tex = OVERRIDE_TEX > 0 ? OVERRIDE_TEX : HOUSE_TEX[variant & 3];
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
            case 4: apartment(loc, 12f, 10f, OVERRIDE_TEX > 0 ? OVERRIDE_TEX : ((variant & 1) == 0 ? 6 : tex)); break;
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
    // ================================================================ v7 CONTENT
    public static final int DECO_CRYPT = 0, DECO_GRAVESTONE = 1, DECO_GRAVE = 2, DECO_PUMPKIN = 3, DECO_SKULLPOST = 4, DECO_LANTERN = 5,
            DECO_COFFIN = 6, DECO_ARCH = 7, DECO_GHOST = 8, DECO_FENCE = 9, DECO_FIRE = 10, DECO_STATUE = 11,
            // v8: procedural Indian monuments 12..24, food stall 25, coconut palm 26 (see LandmarkMeshes)
            DECO_STALL = LandmarkMeshes.FOOD_STALL, DECO_PALM = LandmarkMeshes.PALM,
            DECO_ZIPTOWER = 27, DECO_COUNT = 28;      // v10: Blender zipline tower (models/zip_tower.gxm)

    // ================================================================ v10 ZIPLINES (major city to major city)
    static final String[][] ZIP_PAIRS = {{"Delhi", "Agra"}, {"Agra", "Jaipur"}, {"Jaipur", "Kota"}, {"Delhi", "Amritsar"},
            {"Mumbai", "Goa"}, {"Mumbai", "Ahmedabad"}, {"Lucknow", "Varanasi"}, {"Hyderabad", "Bengaluru"},
            {"Bengaluru", "Chennai"}, {"Kolkata", "Patna"},
            // alternates, used only while fewer than 10 lines could be routed
            {"Delhi", "Lucknow"}, {"Ahmedabad", "Indore"}, {"Nagpur", "Hyderabad"}, {"Kolkata", "Puri"}, {"Chennai", "Madurai"}};
    /** Cable anchor: top of the pulley (tower model: pulley at 18.85 m, 3.35 m in front of the tower axis). */
    public static final float ZIP_TOP = 19.15f, ZIP_ARM = 3.35f, ZIP_HANG = 2.1f;   // tower platform at 17 m

    /** Point on a zipline cable (parabolic sag) at t in [0,1] -> out {x, y, z}. */
    public static void zipPoint(float[] z, float t, float[] out) {
        out[0] = z[0] + (z[3] - z[0]) * t;
        out[1] = z[1] + (z[4] - z[1]) * t - 4f * z[6] * t * (1f - t);
        out[2] = z[2] + (z[5] - z[2]) * t;
    }

    /** Candidate tower spots anywhere in city a (8 m grid), ranked by how far they sit toward bearing (dx,dz). */
    private static java.util.List<float[]> zipTowerSpots(Level.MapDef m, Data d, Terrain t, Poi a, float dx, float dz) {
        java.util.List<Level.WallBox> near = new java.util.ArrayList<Level.WallBox>();
        float R = a.r * 1.05f + 8f;
        for (Level.WallBox w : m.walls)
            if (w.x1 > a.x - R && w.x0 < a.x + R && w.z1 > a.z - R && w.z0 < a.z + R) near.add(w);
        java.util.List<float[]> cand = new java.util.ArrayList<float[]>();
        float rr = a.r * 1.05f;
        for (float gx = -rr; gx <= rr; gx += 8f) for (float gz = -rr; gz <= rr; gz += 8f) {
            if (gx * gx + gz * gz > rr * rr || gx * gx + gz * gz < 100f) continue;
            float x = a.x + gx, z = a.z + gz;
            if (x < 20f || z < 20f || x > t.size - 20f || z > t.size - 20f) continue;
            if (!flatLand(t, x, z, 2.4f, 2.6f)) continue;
            boolean hit = false;
            for (Level.WallBox w : near) if (x + 5f > w.x0 && x - 5f < w.x1 && z + 5f > w.z0 && z - 5f < w.z1) { hit = true; break; }
            if (hit || inMonument(d, x, z, 6f) || onRoad(d, x, z, 6.3f)) continue;
            cand.add(new float[]{x, z, gx * dx + gz * dz});
        }
        java.util.Collections.sort(cand, new java.util.Comparator<float[]>() {
            public int compare(float[] p, float[] q) { return Float.compare(q[2], p[2]); }
        });
        java.util.List<float[]> out = new java.util.ArrayList<float[]>();
        for (float[] c : cand) {
            boolean dup = false;
            for (float[] o : out) if (Math.abs(o[0] - c[0]) + Math.abs(o[1] - c[1]) < 14f) { dup = true; break; }
            if (!dup) out.add(c);
            if (out.size() >= 9) break;
        }
        return out;
    }

    /** True when the hanging rider (feet ZIP_HANG + 2 m clearance below the cable) never meets terrain/buildings/monuments. */
    private static boolean zipClear(Level.MapDef m, Data d, Terrain t, float[] z, java.util.List<Level.WallBox> walls,
                                    java.util.List<float[]> roofs) {
        float[] q = new float[3];
        int n = Math.max(48, (int) (z[7] / 2.5f));
        for (int i = 2; i < n - 1; i++) {                      // cheap terrain pass first
            zipPoint(z, i / (float) n, q);
            if (q[1] - ZIP_HANG - 1.6f < Math.max(0f, t.height(q[0], q[2])) + 0.6f) return false;
        }
        float lx0 = Math.min(z[0], z[3]) - 2f, lx1 = Math.max(z[0], z[3]) + 2f, lz0 = Math.min(z[2], z[5]) - 2f, lz1 = Math.max(z[2], z[5]) + 2f;
        java.util.List<Level.WallBox> wl = new java.util.ArrayList<Level.WallBox>();
        for (Level.WallBox w : walls) if (w.x1 > lx0 && w.x0 < lx1 && w.z1 > lz0 && w.z0 < lz1) wl.add(w);
        for (int i = 2; i < n - 1; i++) {
            zipPoint(z, i / (float) n, q);
            float feet = q[1] - ZIP_HANG - 1.6f;
            for (Level.WallBox w : wl)
                if (q[0] > w.x0 - 0.9f && q[0] < w.x1 + 0.9f && q[2] > w.z0 - 0.9f && q[2] < w.z1 + 0.9f && w.y1 > feet) return false;
            for (float[] r : roofs)
                if (q[0] > r[0] - 0.9f && q[0] < r[2] + 0.9f && q[2] > r[1] - 0.9f && q[2] < r[3] + 0.9f && r[4] + r[5] > feet) return false;
            if (inMonument(d, q[0], q[2], 3f)) return false;
        }
        return true;
    }

    private static void addZiplines(Level.MapDef m, Data d, Terrain t) {
        int made = 0;
        java.util.List<float[]> used = new java.util.ArrayList<float[]>();   // tower spots already taken
        float[] q = new float[3];
        for (String[] pr : ZIP_PAIRS) {
            if (made >= 10) break;
            Poi a = null, b = null;
            for (Poi p : d.pois) { if (p.name.equals(pr[0])) a = p; if (p.name.equals(pr[1])) b = p; }
            if (a == null || b == null) continue;
            float dx = b.x - a.x, dz = b.z - a.z, dl = (float) Math.sqrt(dx * dx + dz * dz);
            if (dl < 60f) continue;
            dx /= dl; dz /= dl;
            java.util.List<float[]> sa = zipTowerSpots(m, d, t, a, dx, dz), sb = zipTowerSpots(m, d, t, b, -dx, -dz);
            for (java.util.List<float[]> L : java.util.Arrays.asList(sa, sb))
                for (int i = L.size() - 1; i >= 0; i--)
                    for (float[] u : used) if (Math.hypot(u[0] - L.get(i)[0], u[1] - L.get(i)[1]) < 16f) { L.remove(i); break; }
            // obstacles in the corridor bounding box (walls / roofs), gathered once per city pair
            float bx0 = Math.min(a.x, b.x) - a.r - b.r, bx1 = Math.max(a.x, b.x) + a.r + b.r;
            float bz0 = Math.min(a.z, b.z) - a.r - b.r, bz1 = Math.max(a.z, b.z) + a.r + b.r;
            java.util.List<Level.WallBox> walls = new java.util.ArrayList<Level.WallBox>();
            for (Level.WallBox w : m.walls) if (w.x1 > bx0 && w.x0 < bx1 && w.z1 > bz0 && w.z0 < bz1) walls.add(w);
            java.util.List<float[]> roofs = new java.util.ArrayList<float[]>();
            for (float[] r : m.roofs) if (r[2] > bx0 && r[0] < bx1 && r[3] > bz0 && r[1] < bz1) roofs.add(r);
            float[] best = null; float[] bestA = null, bestB = null;
            int tries = 0;
            long t0 = System.currentTimeMillis();
            outer:
            for (float sc : new float[]{1f, 1.3f, 1.6f})
            for (float[] ta : sa) for (float[] tb : sb) {
                if (++tries > 240 || System.currentTimeMillis() - t0 > 700) break outer;
                float ex = tb[0] - ta[0], ez = tb[1] - ta[1], el = (float) Math.sqrt(ex * ex + ez * ez);
                if (el < 80f) continue;
                ex /= el; ez /= el;
                float ya = t.height(ta[0], ta[1]), yb = t.height(tb[0], tb[1]);
                float[] z = {ta[0] + ex * ZIP_ARM * sc, ya + ZIP_TOP * sc, ta[1] + ez * ZIP_ARM * sc,
                        tb[0] - ex * ZIP_ARM * sc, yb + ZIP_TOP * sc, tb[1] - ez * ZIP_ARM * sc, 0f, 0f,
                        ta[0], ya, ta[1], tb[0], yb, tb[1], sc};
                z[7] = (float) Math.sqrt((z[3] - z[0]) * (z[3] - z[0]) + (z[4] - z[1]) * (z[4] - z[1]) + (z[5] - z[2]) * (z[5] - z[2]));
                for (float sagK : new float[]{0.012f, 0.005f, 0f}) {
                    z[6] = z[7] * sagK;
                    if (zipClear(m, d, t, z, walls, roofs)) { best = z; bestA = ta; bestB = tb; break outer; }
                }
            }
            if (best == null) { android.util.Log.w("GXV10", "zipline " + pr[0] + "-" + pr[1] + ": no clear route (" + sa.size() + "x" + sb.size() + ")"); continue; }
            float[] z = best, ta = bestA, tb = bestB;
            float ex = (tb[0] - ta[0]), ez = (tb[1] - ta[1]), el = (float) Math.sqrt(ex * ex + ez * ez);
            ex /= el; ez /= el;
            // clear trees out of the cable corridor and from the tower pads
            for (int i = m.props.size() - 1; i >= 0; i--) {
                Level.EnvProp p = m.props.get(i);
                if (p.type != 0 && p.type != 1) continue;
                float vx = z[3] - z[0], vz = z[5] - z[2], l2 = vx * vx + vz * vz;
                float tt = Math.max(0f, Math.min(1f, ((p.x - z[0]) * vx + (p.z - z[2]) * vz) / l2));
                float cx = z[0] + vx * tt - p.x, cz = z[2] + vz * tt - p.z;
                boolean corridor = p.type == 0 && cx * cx + cz * cz < 6.5f * 6.5f;
                boolean pad = Math.hypot(p.x - ta[0], p.z - ta[1]) < 6f || Math.hypot(p.x - tb[0], p.z - tb[1]) < 6f;
                if (corridor || pad) m.props.remove(i);
            }
            m.deco.add(new float[]{DECO_ZIPTOWER, ta[0], z[9] - 0.05f, ta[1], (float) Math.atan2(-ex, -ez), z[14]});
            m.deco.add(new float[]{DECO_ZIPTOWER, tb[0], z[12] - 0.05f, tb[1], (float) Math.atan2(ex, ez), z[14]});
            collider(m, t, ta[0], ta[1], 1.9f * z[14]);
            collider(m, t, tb[0], tb[1], 1.9f * z[14]);
            used.add(ta); used.add(tb);
            m.ziplines.add(z);
            m.zipNames.add(a.name.toUpperCase(java.util.Locale.US) + "|" + b.name.toUpperCase(java.util.Locale.US));
            android.util.Log.i("GXV10", "zip " + pr[0] + "-" + pr[1] + " A " + (int) ta[0] + "," + (int) ta[1] + " B " + (int) tb[0] + "," + (int) tb[1] + " len " + (int) z[7] + " sag " + z[6] + " scale " + z[14]);
            made++;
        }
        android.util.Log.i("GXV10", "ziplines=" + made);
    }

    private static boolean wallsNear(Level.MapDef m, float x, float z, float r) {
        if (m.grid != null) {
            int[] q = QBUF;
            int n = m.grid.query(SpatialGrid.CAT_WALL, x - r, z - r, x + r, z + r, q);
            for (int i = 0; i < n; i++) {
                Level.WallBox w = m.walls.get(q[i]);
                if (x + r > w.x0 && x - r < w.x1 && z + r > w.z0 && z - r < w.z1) return true;
            }
            return false;
        }
        for (int i = 0; i < m.walls.size(); i++) {
            Level.WallBox w = m.walls.get(i);
            if (x + r > w.x0 && x - r < w.x1 && z + r > w.z0 && z - r < w.z1) return true;
        }
        return false;
    }
    private static final int[] QBUF = new int[1024];

    private static boolean propsNear(Level.MapDef m, float x, float z, float r) {
        if (m.grid == null) return false;
        int n = m.grid.query(SpatialGrid.CAT_PROP, x - r, z - r, x + r, z + r, QBUF);
        for (int i = 0; i < n; i++) {
            Level.EnvProp p = m.props.get(QBUF[i]);
            float dx = p.x - x, dz = p.z - z, rr = r + p.radius;
            if (dx * dx + dz * dz < rr * rr) return true;
        }
        return false;
    }

    private static boolean flatLand(Terrain t, float x, float z, float r, float maxDelta) {
        float h = t.height(x, z);
        if (h < 0.4f) return false;
        float a = t.height(x + r, z), b = t.height(x - r, z), c = t.height(x, z + r), e = t.height(x, z - r);
        return Math.abs(a - b) < maxDelta && Math.abs(c - e) < maxDelta && Math.min(Math.min(a, b), Math.min(c, e)) > 0.3f;
    }

    /** v9: public road proximity test (renderer keeps bushes off the asphalt). */
    public static boolean nearRoad(Data d, float x, float z, float pad) { return onRoad(d, x, z, pad); }

    private static boolean onRoad(Data d, float x, float z, float pad) {
        for (float[] r : d.roads) {
            for (int k = 1; k + 3 < r.length; k += 2) {
                float ax = r[k], az = r[k + 1], bx = r[k + 2], bz = r[k + 3];
                float vx = bx - ax, vz = bz - az, l2 = vx * vx + vz * vz + 1e-4f;
                float tt = Math.max(0f, Math.min(1f, ((x - ax) * vx + (z - az) * vz) / l2));
                float px = ax + vx * tt - x, pz = az + vz * tt - z;
                if (px * px + pz * pz < pad * pad) return true;
            }
        }
        return false;
    }

    private static void collider(Level.MapDef m, Terrain t, float x, float z, float r) {
        Level.EnvProp p = new Level.EnvProp(4, x, t.height(x, z), z, r);
        p.kind = 0; p.scale = 1f;
        m.props.add(p);
    }

    private static void deco(Level.MapDef m, Terrain t, int id, float x, float z, float yaw, float sc, float col) {
        m.deco.add(new float[]{id, x, t.height(x, z) - 0.05f, z, yaw, sc});
        if (col > 0f) collider(m, t, x, z, col * sc);
    }

    /** Bhoot Bangla: dark 3-storey mansion + timber wing, graveyard, crypt, skull posts, ghosts, stashes. */
    private static void addHauntedHouse(Level.MapDef m, Data d, Terrain t, Random rng) {
        float sk = m.worldSize / 4000f;
        float[][] cand = {{1260 * sk, 1660 * sk}, {2600 * sk, 1700 * sk}, {1450 * sk, 2650 * sk}, {2280 * sk, 2820 * sk}, {920 * sk, 1560 * sk}};
        float hx = -1, hz = -1;
        float[] lmH = layoutLandmark("haunted");
        if (lmH != null) { hx = lmH[0]; hz = lmH[1] - 9f; }   // complex spans z -13..+31 around the mansion
        if (hx < 0) for (float[] c : cand) {
            for (int k = 0; k < 9 && hx < 0; k++) {
                float x = c[0] + (k % 3 - 1) * 70f, z = c[1] + (k / 3 - 1) * 70f;
                if (!flatLand(t, x, z, 24f, 4.5f)) continue;
                if (wallsNear(m, x, z, 60f)) continue;
                if (onRoad(d, x, z, 26f)) continue;
                boolean poiClash = false;
                for (Poi p : d.pois) if (Math.hypot(p.x - x, p.z - z) < p.r + 70f) { poiClash = true; break; }
                if (poiClash) continue;
                hx = x; hz = z;
            }
            if (hx >= 0) break;
        }
        if (hx < 0) { hx = 1260 * sk; hz = 1660 * sk; }
        float by = t.height(hx, hz);
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) by = Math.max(by, t.height(hx + i * 6f, hz + j * 6f));
        by += 0.05f;
        // flatten-visual plinth
        m.decor.add(new float[]{hx - 15f, by - 3f, hz - 13f, hx + 15f, by + 0.02f, hz + 13f, 0});
        OVERRIDE_TEX = 4;                                    // weathered bricks (chunk builder supports slots 1..11)
        instantiate(m, 4, hx, hz - 2f, 0, by, 1, 2, rng);
        OVERRIDE_TEX = 3;                                    // rusted corrugated wing
        instantiate(m, 0, hx + 12.5f, hz - 1f, 1, by, 0, 2, rng);
        instantiate(m, 1, hx - 11.5f, hz - 1.5f, 3, by, 1, 2, rng);
        OVERRIDE_TEX = -1;
        d.buildings.add(new float[]{13, hx, hz - 2f, 0, by, 12f, 10f, 2});
        d.buildings.add(new float[]{14, hx + 12.5f, hz - 1f, 1, by, 9f, 10.5f, 2});
        // graveyard in front (+Z)
        float gz0 = hz + 12f;
        for (int r = 0; r < 4; r++) for (int c = 0; c < 7; c++) {
            float x = hx - 13f + c * 4.3f + (rng.nextFloat() - 0.5f) * 0.6f, z = gz0 + r * 4f + (rng.nextFloat() - 0.5f) * 0.6f;
            if (Math.abs(x - hx) < 2.6f) continue;           // central path
            deco(m, t, (r + c) % 3 == 0 ? DECO_GRAVE : DECO_GRAVESTONE, x, z, (float) Math.PI + (rng.nextFloat() - 0.5f) * 0.35f, 1f, 0.45f);
        }
        deco(m, t, DECO_CRYPT, hx + 20f, hz + 22f, -1.5708f, 1f, 2.9f);
        deco(m, t, DECO_ARCH, hx, hz + 31f, 0f, 1f, 0f);
        collider(m, t, hx - 2.1f, hz + 31f, 0.45f); collider(m, t, hx + 2.1f, hz + 31f, 0.45f);
        for (int i = 0; i < 12; i++) {
            float x = hx - 3.2f - i * 1.05f, x2 = hx + 3.2f + i * 1.05f;
            deco(m, t, DECO_FENCE, x, hz + 31f, 0f, 1f, 0f);
            deco(m, t, DECO_FENCE, x2, hz + 31f, 0f, 1f, 0f);
        }
        float[][] posts = {{-16, 30}, {16, 30}, {-16, 8}, {16, 8}, {-5, 10}, {5, 10}};
        for (float[] pp : posts) deco(m, t, DECO_SKULLPOST, hx + pp[0], hz + pp[1], rng.nextFloat() * 6f, 1f, 0.35f);
        for (int i = 0; i < 10; i++) {
            float a = i * 0.63f;
            deco(m, t, i % 3 == 0 ? DECO_LANTERN : DECO_PUMPKIN, hx + (float) Math.sin(a) * 9f, hz + 9f + (float) Math.cos(a) * 2.5f, rng.nextFloat() * 6f, 1f, 0f);
        }
        deco(m, t, DECO_FIRE, hx - 3f, hz + 8.5f, 0f, 1f, 0.3f);
        deco(m, t, DECO_FIRE, hx + 3f, hz + 8.5f, 0f, 1f, 0.3f);
        deco(m, t, DECO_COFFIN, hx + 18f, hz + 14f, 0.4f, 1.2f, 0.8f);
        deco(m, t, DECO_COFFIN, hx - 19f, hz + 16f, -0.3f, 1.2f, 0.8f);
        for (int i = 0; i < 4; i++) {   // floating ghosts (animated in the renderer)
            float a = i * 1.57f;
            m.deco.add(new float[]{DECO_GHOST, hx + (float) Math.sin(a) * 14f, by + 2.2f + i * 0.7f, hz + 14f + (float) Math.cos(a) * 9f, a, 1f});
        }
        // hidden stashes in & around the mansion (tier 2)
        m.stashes.add(new float[]{hx + 4.5f, by + 6.02f, hz - 5.5f, 0.3f, 2});
        m.stashes.add(new float[]{hx + 20f, t.height(hx + 20f, hz + 26f), hz + 26f, 3.1f, 2});
        m.stashes.add(new float[]{hx - 19f, t.height(hx - 19f, hz + 20f), hz + 20f, 1.2f, 2});
        m.landmarkNames.add("BHOOT BANGLA");
        m.landmarks.add(new float[]{hx, hz, 40f});

        // GX Victory Statue: a 16 m golden soldier on a hill plinth
        float[][] sc = {{2050 * sk, 2800 * sk}, {1700 * sk, 1250 * sk}, {2850 * sk, 2200 * sk}, {1200 * sk, 1900 * sk}};
        float[] lmS = layoutLandmark("gx_statue");
        if (lmS != null) sc = new float[][]{{lmS[0], lmS[1]}};
        for (float[] c : sc) {
            if (lmS == null && (!flatLand(t, c[0], c[1], 9f, 3f) || wallsNear(m, c[0], c[1], 25f) || onRoad(d, c[0], c[1], 12f))) continue;
            float sy = t.height(c[0], c[1]);
            m.walls.add(new Level.WallBox(c[0] - 4f, sy - 2f, c[1] - 4f, c[0] + 4f, sy + 2.4f, c[1] + 4f, 6));
            m.walls.add(new Level.WallBox(c[0] - 5.5f, sy - 2f, c[1] - 5.5f, c[0] + 5.5f, sy + 0.8f, c[1] + 5.5f, 6));
            m.deco.add(new float[]{DECO_STATUE, c[0], sy + 2.4f, c[1], (float) Math.PI * 0.25f, 9f});
            m.landmarkNames.add("GX VICTORY STATUE");
            m.landmarks.add(new float[]{c[0], c[1], 12f});
            m.pickups.add(new float[]{Level.PK_AWM, c[0] + 6.5f, sy + 0.05f, c[1]});
            m.pickups.add(new float[]{Level.PK_COIN, c[0] - 6.5f, sy + 0.05f, c[1]});
            break;
        }
    }

    /** v8: inside a monument footprint (keeps kiosks / stalls / cars off the Taj Mahal lawns). */
    private static boolean inMonument(Data d, float x, float z, float pad) {
        for (float[] mo : d.monuments) {
            float r = mo[3] + pad;
            if ((mo[1] - x) * (mo[1] - x) + (mo[2] - z) * (mo[2] - z) < r * r) return true;
        }
        return false;
    }

    /** v8: a landmark from the baked layout -> {x, z, rot, w, d, y} or null. */
    private static float[] layoutLandmark(String type) {
        if (LMS == null) return null;
        try {
            for (int i = 0; i < LMS.length(); i++) {
                JSONObject o = LMS.getJSONObject(i);
                if (!type.equals(o.getString("type"))) continue;
                return new float[]{(float) o.getDouble("x"), (float) o.getDouble("z"), o.getInt("rot"),
                        (float) o.getDouble("w"), (float) o.getDouble("d"), (float) o.optDouble("y", 0)};
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** v8: procedural Indian monuments + invisible colliders, placed beside their host cities by the baker. */
    private static void addMonuments(Level.MapDef m, Data d, Terrain t) {
        if (LMS == null) return;
        for (int i = 0; i < LMS.length(); i++) {
            JSONObject o;
            try { o = LMS.getJSONObject(i); } catch (Exception e) { continue; }
            String type = o.optString("type");
            int id = LandmarkMeshes.idForType(type);
            if (id < 0) continue;                  // haunted / gx_statue handled by addHauntedHouse
            float x = (float) o.optDouble("x"), z = (float) o.optDouble("z");
            int rot = o.optInt("rot", 0) & 3;
            float by = t.height(x, z);
            float yaw = rot * (float) (Math.PI * 0.5);
            m.deco.add(new float[]{id, x, by, z, yaw, 1f});
            float cs = (float) Math.cos(yaw), sn = (float) Math.sin(yaw);
            float hw = (float) o.optDouble("w", 20) * 0.5f, hd = (float) o.optDouble("d", 20) * 0.5f;
            // whole footprint: walkable at the base-platform top (0.35 m)
            m.slabs.add(new Level.FloorSlab(x - hw, z - hd, x + hw, z + hd, by + 0.35f, 0.4f, -2));
            for (float[] c : LandmarkMeshes.colliders(id)) {
                float ax = c[1], az = c[2], bx = c[3], bz = c[4];
                float x0 = x + ax * cs + az * sn, z0 = z - ax * sn + az * cs;
                float x1 = x + bx * cs + bz * sn, z1 = z - bx * sn + bz * cs;
                if (c[0] == 0f) m.walls.add(new Level.WallBox(x0, by + c[5], z0, x1, by + c[6], z1, -2));
                else m.slabs.add(new Level.FloorSlab(x0, z0, x1, z1, by + c[5], 0.4f, -2));
            }
            if (id == LandmarkMeshes.STATUE_UNITY) {   // the "Statue of Unity": a giant bronze figure on the pedestal
                m.deco.add(new float[]{DECO_STATUE, x, by + 10.85f, z, yaw, 13.5f, 0.62f, 0.52f, 0.36f});
            }
            String label = o.optString("label", type.toUpperCase());
            d.monuments.add(new float[]{id, x, z, LandmarkMeshes.radius(id)});
            d.monumentNames.add(label);
            m.landmarkNames.add(label);
            m.landmarks.add(new float[]{x, z, LandmarkMeshes.radius(id)});
            // a little reward for sightseeing
            float fx = x + sn * (hd + 3f), fz = z + cs * (hd + 3f);
            m.pickups.add(new float[]{Level.PK_COIN, fx, t.height(fx, fz) + 0.05f, fz});
        }
    }

    /** v8: one street-food stall per city (famous local dish) - eat to heal + get a buff. */
    private static void addFoodStalls(Level.MapDef m, Data d, Terrain t) {
        for (Poi p : d.pois) {
            if (p.food == null || p.food.length() == 0) continue;
            for (int k = 0; k < 80; k++) {
                float a = 1.2f + k * 2.399f, rr = 9f + k * p.r * 0.011f;
                float x = p.x + (float) Math.sin(a) * rr, z = p.z + (float) Math.cos(a) * rr;
                if (!flatLand(t, x, z, 2.2f, 1.0f) || wallsNear(m, x, z, 3.0f) || propsNear(m, x, z, 2.8f) || inMonument(d, x, z, 3f)) continue;
                boolean nearKiosk = false;
                for (float[] kk : m.kiosks) if (Math.abs(kk[0] - x) + Math.abs(kk[2] - z) < 7f) { nearKiosk = true; break; }
                if (nearKiosk) continue;
                float yaw = (float) Math.atan2(p.x - x, p.z - z);   // serving side faces the city centre
                if (k == 0) yaw = 0f;
                Stall s = new Stall();
                s.x = x; s.z = z; s.y = t.height(x, z); s.yaw = yaw; s.poi = p;
                d.stalls.add(s);
                m.deco.add(new float[]{DECO_STALL, x, s.y, z, yaw, 1f});
                collider(m, t, x, z, 1.3f);
                break;
            }
        }
    }

    /** One GX shop terminal per POI, on free flat ground near the centre. */
    private static void addKiosks(Level.MapDef m, Data d, Terrain t) {
        for (Poi p : d.pois) {
            for (int k = 0; k < 40; k++) {
                float a = k * 2.399f, rr = 6f + k * p.r * 0.018f;
                float x = p.x + (float) Math.sin(a) * rr, z = p.z + (float) Math.cos(a) * rr;
                if (!flatLand(t, x, z, 2.5f, 1.2f) || wallsNear(m, x, z, 3.2f) || propsNear(m, x, z, 2.5f) || inMonument(d, x, z, 3f)) continue;
                float yaw = (float) Math.atan2(p.x - x, p.z - z);
                if (k == 0) yaw = 0f;
                m.kiosks.add(new float[]{x, t.height(x, z), z, yaw});
                collider(m, t, x, z, 0.85f);
                break;
            }
        }
    }

    /** Hidden loot stashes: tucked beside trees and rocks on the outskirts of every POI. */
    private static void addStashes(Level.MapDef m, Data d, Terrain t, Random rng) {
        for (Poi p : d.pois) {
            int want = 2 + (p.r > 150f ? 1 : 0);
            for (int k = 0, got = 0; k < 120 && got < want; k++) {
                float a = rng.nextFloat() * 6.283f, rr = p.r * (1.05f + rng.nextFloat() * 0.9f);
                float x = p.x + (float) Math.sin(a) * rr, z = p.z + (float) Math.cos(a) * rr;
                if (!flatLand(t, x, z, 1.5f, 1.4f)) continue;
                // hide next to a tree / rock
                int n = m.grid.query(SpatialGrid.CAT_PROP, x - 18f, z - 18f, x + 18f, z + 18f, QBUF);
                Level.EnvProp best = null;
                for (int i = 0; i < n; i++) { Level.EnvProp e = m.props.get(QBUF[i]); if (e.type <= 1) { best = e; break; } }
                if (best == null) continue;
                float sx = best.x + (float) Math.sin(a) * (best.radius + 0.9f), sz = best.z + (float) Math.cos(a) * (best.radius + 0.9f);
                if (wallsNear(m, sx, sz, 1.2f) || t.height(sx, sz) < 0.4f) continue;
                m.stashes.add(new float[]{sx, t.height(sx, sz), sz, rng.nextFloat() * 6.283f, p.kind.equals("military") ? 2 : (rng.nextFloat() < 0.3f ? 1 : 0)});
                got++;
            }
        }
    }

    /** Extra outdoor loot on POI streets so landing zones are rich. */
    private static void addStreetLoot(Level.MapDef m, Data d, Terrain t, Random rng) {
        for (Poi p : d.pois) {
            int want = 6 + (int) (p.r / 40f);
            for (int k = 0, got = 0; k < want * 6 && got < want; k++) {
                float a = rng.nextFloat() * 6.283f, rr = (float) Math.sqrt(rng.nextFloat()) * p.r;
                float x = p.x + (float) Math.sin(a) * rr, z = p.z + (float) Math.cos(a) * rr;
                if (t.height(x, z) < 0.4f || wallsNear(m, x, z, 0.8f) || propsNear(m, x, z, 0.6f)) continue;
                m.pickups.add(new float[]{rollLoot(rng, tierAt(d, x, z)), x, t.height(x, z) + 0.02f, z});
                got++;
            }
        }
    }

    /** v7/v8: fill BHARAT with 100+ vehicles of 15 types (cities, highways, military, coast). */
    private static void addExtraVehicles(Level.MapDef m, Data d, Terrain t, Random rng) {
        // re-skin some of the layout's jeeps/pickups for variety
        for (int i = 0; i < m.vehicles.size(); i++) {
            float[] v = m.vehicles.get(i);
            if (i % 3 == 1) v[0] = VehicleTypes.SEDAN;
            else if (i % 5 == 2) v[0] = VehicleTypes.TEMPO;
        }
        int[] city = {VehicleTypes.SEDAN, VehicleTypes.TAXI, VehicleTypes.BUS, VehicleTypes.TEMPO, VehicleTypes.MOTO, VehicleTypes.CYCLE,
                VehicleTypes.POLICE, VehicleTypes.AMBULANCE, VehicleTypes.TRUCK, VehicleTypes.SPORTS, VehicleTypes.TAXI, VehicleTypes.MOTO};
        int[] village = {VehicleTypes.TEMPO, VehicleTypes.CYCLE, VehicleTypes.MOTO, VehicleTypes.PICKUP, VehicleTypes.JEEP, VehicleTypes.SEDAN, VehicleTypes.TRUCK, VehicleTypes.ARMORED, VehicleTypes.CYCLE};
        int[] military = {VehicleTypes.TANK, VehicleTypes.ARMORED, VehicleTypes.TRUCK, VehicleTypes.JEEP, VehicleTypes.TANK, VehicleTypes.ARMORED};
        int[] industrial = {VehicleTypes.TRUCK, VehicleTypes.ARMORED, VehicleTypes.PICKUP, VehicleTypes.TEMPO, VehicleTypes.MOTO, VehicleTypes.JEEP};
        for (Poi p : d.pois) {
            int[] pool = p.kind.equals("city") || p.kind.equals("town") || p.kind.equals("school") ? city
                    : (p.kind.equals("military") || p.kind.equals("prison") ? military
                    : (p.kind.startsWith("containers") || p.kind.equals("quarry") ? industrial : village));
            int want = 3 + (p.r >= 60f ? 1 : 0) + (p.kind.equals("city") ? 1 : 0) + (p.kind.equals("military") ? 3 : 0);
            for (int k = 0, got = 0; k < 160 && got < want; k++) {
                float a = rng.nextFloat() * 6.283f, rr = p.r * (0.25f + rng.nextFloat() * 1.0f);
                float x = p.x + (float) Math.sin(a) * rr, z = p.z + (float) Math.cos(a) * rr;
                int type = pool[(got + k) % pool.length];
                if (tryPlaceVehicle(m, d, t, type, x, z, rng.nextFloat() * 6.283f, true)) got++;
            }
        }
        // along roads: one every ~350 m
        int ri = 0;
        int[] roadPool = {VehicleTypes.SEDAN, VehicleTypes.MOTO, VehicleTypes.TRUCK, VehicleTypes.TEMPO, VehicleTypes.JEEP, VehicleTypes.BUS,
                VehicleTypes.TAXI, VehicleTypes.PICKUP, VehicleTypes.SPORTS, VehicleTypes.ARMORED, VehicleTypes.POLICE, VehicleTypes.CYCLE};
        for (float[] r : d.roads) {
            if (r[0] >= 2f) continue;                     // town streets are already covered by POI vehicles
            float acc = 0f;
            for (int k = 1; k + 3 < r.length; k += 2) {
                float ax = r[k], az = r[k + 1], bx = r[k + 2], bz = r[k + 3];
                float len = (float) Math.hypot(bx - ax, bz - az);
                acc += len;
                if (acc < 130f) continue;
                acc = 0f;
                float yaw = (float) Math.atan2(bx - ax, bz - az);
                float nx = (float) Math.cos(yaw), nz = -(float) Math.sin(yaw);
                float side = (ri & 1) == 0 ? 5.5f : -5.5f;
                tryPlaceVehicle(m, d, t, roadPool[ri++ % roadPool.length], (ax + bx) * 0.5f + nx * side, (az + bz) * 0.5f + nz * side, yaw, false);
            }
        }
        // speed boats on the coast / lakes (shallow water next to land)
        int boats = 0;
        for (int k = 0; k < 30000 && boats < 22; k++) {
            float x = 120f + rng.nextFloat() * (m.worldSize - 240f), z = 120f + rng.nextFloat() * (m.worldSize - 240f);
            float h = t.height(x, z);
            if (h > -1.8f || h < -9f) continue;
            boolean landNear = false;
            float yaw = 0f;
            for (int j = 0; j < 8; j++) {
                float a = j * 0.785f;
                if (t.height(x + (float) Math.sin(a) * 34f, z + (float) Math.cos(a) * 34f) > 0.4f) { landNear = true; yaw = a + (float) Math.PI * 0.5f; break; }
            }
            if (!landNear) continue;
            boolean clash = false;
            for (float[] v : m.vehicles) if (Math.abs(v[1] - x) + Math.abs(v[2] - z) < 60f) { clash = true; break; }
            if (clash) continue;
            m.vehicles.add(new float[]{VehicleTypes.BOAT, x, z, yaw});
            boats++;
        }
    }

    private static boolean tryPlaceVehicle(Level.MapDef m, Data d, Terrain t, int type, float x, float z, float yaw, boolean poi) {
        float hl = VehicleTypes.HALF_L[type], hw = VehicleTypes.HALF_W[type];
        if (x < 30f || z < 30f || x > m.worldSize - 30f || z > m.worldSize - 30f) return false;
        if (inMonument(d, x, z, 4f)) return false;
        if (!flatLand(t, x, z, Math.max(hl, 1.5f), type == VehicleTypes.TANK ? 2.0f : 1.1f)) return false;
        float fx = (float) Math.sin(yaw), fz = (float) Math.cos(yaw);
        for (int k = -1; k <= 1; k++) {
            float px = x + fx * hl * k, pz = z + fz * hl * k;
            if (wallsNear(m, px, pz, hw + 0.8f) || propsNear(m, px, pz, hw + 0.5f)) return false;
        }
        for (float[] v : m.vehicles) {
            float dx = v[1] - x, dz = v[2] - z;
            if (dx * dx + dz * dz < (hl + 6f) * (hl + 6f)) return false;
        }
        m.vehicles.add(new float[]{type, x, z, yaw});
        return true;
    }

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

        FloatBag[] tb = fbags(NC), tp = fbags(NC), rk = fbags(NC), pl = fbags(NC);
        for (Level.EnvProp p : m.props) {
            if (p.type >= 4) continue;          // v7 collision-only props (landmarks, kiosks)
            int c = cidx(C, cs, p.x, p.z);
            FloatBag bag = p.type == 1 ? rk[c] : (p.kind == 1 ? tp[c] : (p.kind == 2 ? pl[c] : tb[c]));
            bag.add(p.x); bag.add(p.y); bag.add(p.z); bag.add(p.scale);
        }
        d.cTreesBroad = new float[NC][]; d.cTreesPine = new float[NC][]; d.cRocks = new float[NC][]; d.cTreesPalm = new float[NC][];
        for (int c = 0; c < NC; c++) { d.cTreesBroad[c] = tb[c].arr(); d.cTreesPine[c] = tp[c].arr(); d.cRocks[c] = rk[c].arr(); d.cTreesPalm[c] = pl[c].arr(); }

        // proxies: one coloured box + roof cap per building, grouped per chunk
        FloatBag[] px = fbags(NC);
        for (float[] b : d.buildings) {
            int type = (int) b[0];
            float x = b[1], z = b[2], by = b[4], bw = b[5], bd = b[6];
            float hgt = type == 13 ? 9.3f : type == 14 ? 6.2f : type == 4 ? 9.3f : (type == 5 || type == 11 ? 6.9f : (type == 7 ? 9.3f : (type == 3 ? 6.6f : (type == 0 ? 6.2f : (type == 6 ? 2.6f : (type == 8 ? 6.2f : 3.2f))))));
            float r = 0.86f, g = 0.80f, bl = 0.66f;
            if (type == 3 || type == 7) { r = 0.62f; g = 0.66f; bl = 0.68f; }
            else if (type == 6) { r = 0.75f; g = 0.30f; bl = 0.18f; }
            else if (type == 5) { r = 0.70f; g = 0.40f; bl = 0.32f; }
            else if (type == 4 || type == 9 || type == 11) { r = 0.70f; g = 0.70f; bl = 0.68f; }
            if (type == 13 || type == 14) { r = 0.26f; g = 0.22f; bl = 0.24f; }   // Bhoot Bangla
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
