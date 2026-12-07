package com.godex.gxfps;

import java.util.ArrayList;
import java.util.List;

/**
 * GX Dead Zone v5.0 - Battlegrounds 3D (Free Fire Open-World & TDM Architecture).
 * Defines analytic 3D multi-story buildings (ground + 2nd floor + rooftops),
 * real 3D window/door openings, climbable 3D staircases, balconies, roads,
 * trees, vehicle spawns, and loot zones for:
 *   Mode 0: CLASSIC BR   (72m x 72m Bermuda-style Open World + Safe Zone)
 *   Mode 1: CLASH TDM    (38m x 38m Symmetrical 2-Story Pro Arena)
 *   Mode 2: SURVIVAL     (52m x 52m Town Center Wave Holdout)
 */
public class Level {

    public static final int MODE_CLASSIC_BR = 0;
    public static final int MODE_CLASH_TDM = 1;
    public static final int MODE_SURVIVAL = 2;
    public static final int MODE_TRAINING = 3;

    public static final String[] MODE_NAMES = {
        "CLASSIC  \u2022  BHARAT",
        "TEAM DEATHMATCH",
        "SURVIVAL",
        "TRAINING GROUND"
    };

    public static final String[] MODE_SUBS = {
        "100 Players \u2022 4x4 km Island \u2022 Plane Drop, Parachute, Airdrops",
        "4v4 Close-Combat Arena \u2022 Instant Gear \u2022 First to 20",
        "Town Holdout \u2022 Endless Squad Waves \u2022 Vehicles & Loot",
        "All Weapons \u2022 Infinite Ammo \u2022 Targets, Vehicles & Shield Wall"
    };

    // Texture IDs used by WorldBuilder & GameView:
    // 1 = Stucco Cream/Yellow House, 2 = Stucco Coastal Blue House,
    // 3 = Industrial Steel/Factory,  4 = Red Brick Villa,
    // 5 = Wood Planks (2nd floor / stairs), 6 = Concrete / Stone Trim,
    // 7 = Shipping Container (Red/Orange),  8 = Gloo Wall Crystal Hex,
    // 9 = Bermuda Grass Terrain, 10 = Asphalt Road, 11 = Roof Tile / Terrace

    /** Solid 3D axis-aligned box for walls, pillars, parapets, containers & cover. */
    public static class WallBox {
        public final float x0, y0, z0, x1, y1, z1;
        public final int tex;

        public WallBox(float x0, float y0, float z0, float x1, float y1, float z1, int tex) {
            this.x0 = Math.min(x0, x1);
            this.y0 = Math.min(y0, y1);
            this.z0 = Math.min(z0, z1);
            this.x1 = Math.max(x0, x1);
            this.y1 = Math.max(y0, y1);
            this.z1 = Math.max(z0, z1);
            this.tex = tex;
        }
    }

    /** Walkable horizontal floor/roof deck slab (e.g., 2nd floor at y=3.0m or roof at y=3.2m). */
    public static class FloorSlab {
        public final float x0, z0, x1, z1;
        public final float yTop, thickness;
        public final int tex;

        public FloorSlab(float x0, float z0, float x1, float z1, float yTop, float thickness, int tex) {
            this.x0 = Math.min(x0, x1);
            this.z0 = Math.min(z0, z1);
            this.x1 = Math.max(x0, x1);
            this.z1 = Math.max(z0, z1);
            this.yTop = yTop;
            this.thickness = thickness;
            this.tex = tex;
        }
    }

    /**
     * Climbable 3D staircase ramp!
     * dir: 0 = climbs +Z (z0 -> z1), 1 = climbs -Z (z1 -> z0),
     *      2 = climbs +X (x0 -> x1), 3 = climbs -X (x1 -> x0).
     */
    public static class StairRamp {
        public final float x0, z0, x1, z1;
        public final float yLow, yHigh;
        public final int dir;
        public final int tex;

        public StairRamp(float x0, float z0, float x1, float z1, float yLow, float yHigh, int dir, int tex) {
            this.x0 = Math.min(x0, x1);
            this.z0 = Math.min(z0, z1);
            this.x1 = Math.max(x0, x1);
            this.z1 = Math.max(z0, z1);
            this.yLow = yLow;
            this.yHigh = yHigh;
            this.dir = dir;
            this.tex = tex;
        }

        public float heightAt(float x, float z) {
            float t;
            if (dir == 0) t = (z - z0) / Math.max(0.01f, z1 - z0);
            else if (dir == 1) t = (z1 - z) / Math.max(0.01f, z1 - z0);
            else if (dir == 2) t = (x - x0) / Math.max(0.01f, x1 - x0);
            else t = (x1 - x) / Math.max(0.01f, x1 - x0);
            if (t < 0f) t = 0f;
            if (t > 1f) t = 1f;
            return yLow + (yHigh - yLow) * t;
        }
    }

    /** Decorative/cover outdoor object: 0=Pine/Palm Tree, 1=Boulder, 2=Supply Crate, 3=Fuel Barrel */
    public static class EnvProp {
        public final int type;
        public final float x, y, z, radius;
        public int kind = -1;       // v6: tree species (0 = broadleaf, 1 = pine) / rock variant
        public float scale = 1f;    // v6: instance scale

        public EnvProp(int type, float x, float y, float z, float radius) {
            this.type = type;
            this.x = x; this.y = y; this.z = z;
            this.radius = radius;
        }
    }

    /** Road strip on y=0.01m for visual road network. */
    public static class RoadRect {
        public final float x0, z0, x1, z1;
        public final boolean ns; // true = North-South lane markings

        public RoadRect(float x0, float z0, float x1, float z1, boolean ns) {
            this.x0 = x0; this.z0 = z0; this.x1 = x1; this.z1 = z1;
            this.ns = ns;
        }
    }

    /** Complete built map data for a game mode. */
    public static class MapDef {
        public float worldSize;          // map spans [0 .. worldSize] in X and Z
        public Terrain terrain;          // v6: heightfield (null = flat y=0 arena)
        public SpatialGrid grid;         // v6: broadphase (null = linear scans on small maps)
        public BigMap.Data big;          // v6: island metadata (POIs, chunks, proxies)
        public Bridges bridges;          // v10.1: road-following bridge decks (Bharat map)
        public Railway railway;          // v10.2: the Vande Bharat line (Bharat map)
        public boolean training;         // v6: training ground
        public float playerX, playerY, playerZ, playerYaw;
        public final List<WallBox> walls = new ArrayList<WallBox>();
        public final List<FloorSlab> slabs = new ArrayList<FloorSlab>();
        public final List<StairRamp> stairs = new ArrayList<StairRamp>();
        public final List<EnvProp> props = new ArrayList<EnvProp>();
        public final List<RoadRect> roads = new ArrayList<RoadRect>();
        public final List<float[]> spawns = new ArrayList<float[]>();   // {x, y, z}
        public final List<float[]> pickups = new ArrayList<float[]>();  // {type, x, y, z}
        public final List<float[]> vehicles = new ArrayList<float[]>(); // {type(0=Jeep,1=Pickup), x, z, yaw}
        public final List<float[]> decor = new ArrayList<float[]>();    // visual-only {x0,y0,z0,x1,y1,z1,kind}
        public final List<float[]> roofs = new ArrayList<float[]>();    // pitched hip roofs {x0,z0,x1,z1,yBase,rise}
        // ---- v7 Bharat Battle Royale
        public final List<float[]> kiosks = new ArrayList<float[]>();   // GX shop terminals {x, y, z, yaw}
        public final List<float[]> stashes = new ArrayList<float[]>();  // hidden loot chests {x, y, z, yaw, tier}
        public final List<float[]> deco = new ArrayList<float[]>();     // landmark meshes {meshId, x, y, z, yaw, scale}
        public final List<String> landmarkNames = new ArrayList<String>();
        public final List<float[]> landmarks = new ArrayList<float[]>(); // {x, z, r}
        // v10 ziplines {ax,ay,az, bx,by,bz, sag, len, towerA x,y,z, towerB x,y,z}; names "DELHI|AGRA"
        public final List<float[]> ziplines = new ArrayList<float[]>();
        public final List<String> zipNames = new ArrayList<String>();
    }

    // Pickup type IDs:
    // 0 = Medkit, 1 = Ammo Pack, 2 = M1887 Shotgun, 3 = MP40 SMG,
    // 4 = SCAR Assault Rifle, 5 = AWM Sniper, 6 = Gloo Wall x2,
    // 7 = Armor Vest Upgrade, 8 = Ballistic Helmet Upgrade
    public static final int PK_MEDKIT = 0;
    public static final int PK_AMMO = 1;
    public static final int PK_SHOTGUN = 2;
    public static final int PK_MP40 = 3;
    public static final int PK_SCAR = 4;
    public static final int PK_AWM = 5;
    public static final int PK_GLOO = 6;
    public static final int PK_VEST = 7;
    public static final int PK_HELMET = 8;
    public static final int PK_COIN = 9;      // v7: bag of coins (value in Pickup.value)
    public static final int PK_FRAG = 10;     // v7: 2x frag grenade
    public static final int PK_SMOKE = 11;    // v7: 2x smoke grenade

    // Visual-only architectural detail collected while building (window frames, sills, shutters, door frames, roofs)
    static final List<float[]> PENDING_DECOR = new ArrayList<float[]>();
    static final List<float[]> PENDING_ROOFS = new ArrayList<float[]>();

    public static MapDef buildMap(int mode) {
        synchronized (PENDING_DECOR) {
            PENDING_DECOR.clear();
            PENDING_ROOFS.clear();
            MapDef m;
            if (mode == MODE_CLASH_TDM) m = buildClashArena();
            else if (mode == MODE_SURVIVAL) m = buildSurvivalTown();
            else if (mode == MODE_TRAINING) m = buildTrainingGround();
            else m = buildClassicBermuda();   // lobby backdrop / fallback when the island is not loaded
            m.decor.addAll(PENDING_DECOR);
            m.roofs.addAll(PENDING_ROOFS);
            PENDING_DECOR.clear();
            PENDING_ROOFS.clear();
            return m;
        }
    }

    static void decorBox(float x0, float y0, float z0, float x1, float y1, float z1, int kind) {
        PENDING_DECOR.add(new float[]{Math.min(x0, x1), Math.min(y0, y1), Math.min(z0, z1),
                Math.max(x0, x1), Math.max(y0, y1), Math.max(z0, z1), kind});
    }

    /** Adds window/door trim + sills + mullions + open shutters around an opening (visual only, no collision). */
    static void addOpeningDecor(boolean alongX, float a0, float a1, float wallC, float yLo, float yHi, boolean door) {
        float t = 0.26f * 0.5f + 0.05f;   // trim sticks out 5cm from each wall face
        float fw = 0.09f;                 // trim width
        float w0 = wallC - t, w1 = wallC + t;
        if (alongX) {
            decorBox(a0 - fw, yLo, w0, a0, yHi + fw, w1, 0);
            decorBox(a1, yLo, w0, a1 + fw, yHi + fw, w1, 0);
            decorBox(a0 - fw, yHi, w0, a1 + fw, yHi + fw, w1, 0);
        } else {
            decorBox(w0, yLo, a0 - fw, w1, yHi + fw, a0, 0);
            decorBox(w0, yLo, a1, w1, yHi + fw, a1 + fw, 0);
            decorBox(w0, yHi, a0 - fw, w1, yHi + fw, a1 + fw, 0);
        }
        if (door) return;
        // Protruding stone sill
        float s0 = wallC - t - 0.06f, s1 = wallC + t + 0.06f;
        if (alongX) decorBox(a0 - 0.16f, yLo - 0.07f, s0, a1 + 0.16f, yLo + 0.02f, s1, 0);
        else decorBox(s0, yLo - 0.07f, a0 - 0.16f, s1, yLo + 0.02f, a1 + 0.16f, 0);
        // Slim upper transom bar (keeps the opening shootable / jumpable)
        float ym = yHi - 0.30f;
        if (alongX) decorBox(a0, ym, wallC - 0.025f, a1, ym + 0.05f, wallC + 0.025f, 0);
        else decorBox(wallC - 0.025f, ym, a0, wallC + 0.025f, ym + 0.05f, a1, 0);
        // Open wooden louvre shutters folded flat against the outer face on both sides
        float sw = Math.min(0.55f, (a1 - a0) * 0.30f);
        float of0 = wallC + 0.13f, of1 = wallC + 0.19f;
        float of0b = wallC - 0.19f, of1b = wallC - 0.13f;
        if (alongX) {
            decorBox(a0 - fw - sw, yLo + 0.02f, of0, a0 - fw - 0.02f, yHi, of1, 1);
            decorBox(a1 + fw + 0.02f, yLo + 0.02f, of0, a1 + fw + sw, yHi, of1, 1);
            decorBox(a0 - fw - sw, yLo + 0.02f, of0b, a0 - fw - 0.02f, yHi, of1b, 1);
            decorBox(a1 + fw + 0.02f, yLo + 0.02f, of0b, a1 + fw + sw, yHi, of1b, 1);
        } else {
            decorBox(of0, yLo + 0.02f, a0 - fw - sw, of1, yHi, a0 - fw - 0.02f, 1);
            decorBox(of0, yLo + 0.02f, a1 + fw + 0.02f, of1, yHi, a1 + fw + sw, 1);
            decorBox(of0b, yLo + 0.02f, a0 - fw - sw, of1b, yHi, a0 - fw - 0.02f, 1);
            decorBox(of0b, yLo + 0.02f, a1 + fw + 0.02f, of1b, yHi, a1 + fw + sw, 1);
        }
    }

    // ================================================================ BUILDING HELPERS
    static void addWallSegWithDoorOrWin(List<WallBox> w,
            float x0, float z0, float x1, float z1, float y0, float y1,
            int mode, int tex) {
        // mode: 0 = solid wall, 1 = wide doorway (1.8m wide, 2.2m high), 2 = window (2.2m wide, sill 0.95..2.10m)
        float thick = 0.26f;
        boolean alongX = Math.abs(x1 - x0) > Math.abs(z1 - z0);
        if (mode == 0) {
            if (alongX) w.add(new WallBox(x0, y0, z0 - thick * 0.5f, x1, y1, z0 + thick * 0.5f, tex));
            else w.add(new WallBox(x0 - thick * 0.5f, y0, z0, x0 + thick * 0.5f, y1, z1, tex));
            return;
        }
        float len = alongX ? Math.abs(x1 - x0) : Math.abs(z1 - z0);
        float openW = (mode == 1) ? 1.9f : 2.3f;
        float side = Math.max(0.4f, (len - openW) * 0.5f);
        float h = y1 - y0;

        if (alongX) {
            float xa = Math.min(x0, x1), xb = Math.max(x0, x1);
            addOpeningDecor(true, xa + side, xb - side, z0,
                    mode == 1 ? y0 : y0 + 0.92f, y0 + Math.min(mode == 1 ? 2.25f : 2.12f, h - 0.3f), mode == 1);
            w.add(new WallBox(xa, y0, z0 - thick * 0.5f, xa + side, y1, z0 + thick * 0.5f, tex));
            w.add(new WallBox(xb - side, y0, z0 - thick * 0.5f, xb, y1, z0 + thick * 0.5f, tex));
            if (mode == 1) {
                w.add(new WallBox(xa + side, y0 + Math.min(2.25f, h - 0.3f), z0 - thick * 0.5f,
                        xb - side, y1, z0 + thick * 0.5f, tex));
            } else {
                w.add(new WallBox(xa + side, y0, z0 - thick * 0.5f, xb - side, y0 + 0.92f, z0 + thick * 0.5f, tex));
                w.add(new WallBox(xa + side, y0 + Math.min(2.12f, h - 0.3f), z0 - thick * 0.5f,
                        xb - side, y1, z0 + thick * 0.5f, tex));
            }
        } else {
            float za = Math.min(z0, z1), zb = Math.max(z0, z1);
            addOpeningDecor(false, za + side, zb - side, x0,
                    mode == 1 ? y0 : y0 + 0.92f, y0 + Math.min(mode == 1 ? 2.25f : 2.12f, h - 0.3f), mode == 1);
            w.add(new WallBox(x0 - thick * 0.5f, y0, za, x0 + thick * 0.5f, y1, za + side, tex));
            w.add(new WallBox(x0 - thick * 0.5f, y0, zb - side, x0 + thick * 0.5f, y1, zb, tex));
            if (mode == 1) {
                w.add(new WallBox(x0 - thick * 0.5f, y0 + Math.min(2.25f, h - 0.3f), za + side,
                        x0 + thick * 0.5f, y1, zb - side, tex));
            } else {
                w.add(new WallBox(x0 - thick * 0.5f, y0, za + side, x0 + thick * 0.5f, y0 + 0.92f, zb - side, tex));
                w.add(new WallBox(x0 - thick * 0.5f, y0 + Math.min(2.12f, h - 0.3f), za + side,
                        x0 + thick * 0.5f, y1, zb - side, tex));
            }
        }
    }

    /**
     * Builds a complete Free Fire Bermuda-style 2-Story Enterable House!
     * Footprint: [hx .. hx+W] x [hz .. hz+D], Ground y=0..3.0m, 2nd Floor y=3.0..6.0m, Roof y=6.0m,
     * plus an interior climbable staircase along the West wall and a walk-out 2nd-floor South balcony!
     */
    static void addTwoStoryHouse(MapDef m, float hx, float hz, float W, float D, int wallTex) {
        float h1 = 3.0f, h2 = 6.0f;

        // Ground floor outer walls: Front (South z+D) & Back (North z) doorways, East/West windows!
        addWallSegWithDoorOrWin(m.walls, hx, hz + D, hx + W, hz + D, 0f, h1, 1, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx, hz, hx + W, hz, 0f, h1, 1, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx, hz, hx, hz + D, 0f, h1, 2, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx + W, hz, hx + W, hz + D, 0f, h1, 2, wallTex);

        // Interior staircase along West wall: x in [hx+0.4 .. hx+2.2], z in [hz+1.2 .. hz+D-1.2]
        float sx0 = hx + 0.35f, sx1 = hx + 2.15f;
        float sz0 = hz + 1.3f, sz1 = hz + D - 1.4f;
        m.stairs.add(new StairRamp(sx0, sz0, sx1, sz1, 0f, h1, 0, 5));

        // 2nd Floor Deck Slabs (leaving stairwell opening [sx0..sx1] x [sz0..sz1] open!)
        // Main East portion of 2nd floor: [sx1 .. hx+W] x [hz .. hz+D]
        m.slabs.add(new FloorSlab(sx1, hz, hx + W, hz + D, h1, 0.22f, 5));
        // North landing strip in front of stair bottom
        m.slabs.add(new FloorSlab(hx, hz, sx1, sz0, h1, 0.22f, 5));
        // South top-of-stairs landing strip
        m.slabs.add(new FloorSlab(hx, sz1, sx1, hz + D, h1, 0.22f, 5));

        // Walk-out 2nd-floor South Balcony (extends +2.0m south from hz+D) + low safety railings!
        m.slabs.add(new FloorSlab(hx + 1.2f, hz + D, hx + W - 1.2f, hz + D + 2.0f, h1, 0.20f, 6));
        m.walls.add(new WallBox(hx + 1.2f, h1, hz + D + 1.85f, hx + W - 1.2f, h1 + 0.92f, hz + D + 2.0f, 6));
        m.walls.add(new WallBox(hx + 1.2f, h1, hz + D, hx + 1.35f, h1 + 0.92f, hz + D + 2.0f, 6));
        m.walls.add(new WallBox(hx + W - 1.35f, h1, hz + D, hx + W - 1.2f, h1 + 0.92f, hz + D + 2.0f, 6));

        // 2nd Floor Walls: South doorway out to balcony, North/East/West sniper windows!
        addWallSegWithDoorOrWin(m.walls, hx, hz + D, hx + W, hz + D, h1, h2, 1, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx, hz, hx + W, hz, h1, h2, 2, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx, hz, hx, hz + D, h1, h2, 2, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx + W, hz, hx + W, hz + D, h1, h2, 2, wallTex);

        // Corner concrete trim pillars
        float[][] corners = {{hx, hz}, {hx + W, hz}, {hx, hz + D}, {hx + W, hz + D}};
        for (int i = 0; i < 4; i++) {
            float cx = corners[i][0], cz = corners[i][1];
            m.walls.add(new WallBox(cx - 0.22f, 0f, cz - 0.22f, cx + 0.22f, h2 + 0.25f, cz + 0.22f, 6));
        }

        // Top Roof Slab (with 0.35m overhang eaves!)
        m.slabs.add(new FloorSlab(hx - 0.35f, hz - 0.35f, hx + W + 0.35f, hz + D + 0.35f, h2 + 0.20f, 0.24f, 11));
        // Pitched terracotta hip roof above the slab (visual) + floor-level cornice bands
        PENDING_ROOFS.add(new float[]{hx - 0.55f, hz - 0.55f, hx + W + 0.55f, hz + D + 0.55f, h2 + 0.20f, 1.65f});
        decorBox(hx - 0.20f, h1 - 0.12f, hz - 0.20f, hx + W + 0.20f, h1 + 0.06f, hz - 0.12f, 0);
        decorBox(hx - 0.20f, h1 - 0.12f, hz + D + 0.12f, hx + W + 0.20f, h1 + 0.06f, hz + D + 0.20f, 0);
        decorBox(hx - 0.20f, h1 - 0.12f, hz - 0.20f, hx - 0.12f, h1 + 0.06f, hz + D + 0.20f, 0);
        decorBox(hx + W + 0.12f, h1 - 0.12f, hz - 0.20f, hx + W + 0.20f, h1 + 0.06f, hz + D + 0.20f, 0);
        // Balcony balusters (white columns under the rail)
        for (float bx = hx + 1.5f; bx < hx + W - 1.4f; bx += 0.42f) {
            decorBox(bx - 0.035f, h1, hz + D + 1.86f, bx + 0.035f, h1 + 0.86f, hz + D + 1.99f, 0);
        }
        decorBox(hx + 1.15f, h1 + 0.90f, hz + D + 1.80f, hx + W - 1.15f, h1 + 1.00f, hz + D + 2.05f, 0);
    }

    /** Single-story Village House / Garage with windows, doorway & walkable flat roof via outside stairs! */
    static void addRoofClimbHouse(MapDef m, float hx, float hz, float W, float D, int wallTex, boolean extStairs) {
        float h1 = 3.1f;
        addWallSegWithDoorOrWin(m.walls, hx, hz + D, hx + W, hz + D, 0f, h1, 1, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx, hz, hx + W, hz, 0f, h1, 2, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx, hz, hx, hz + D, 0f, h1, 1, wallTex);
        addWallSegWithDoorOrWin(m.walls, hx + W, hz, hx + W, hz + D, 0f, h1, 2, wallTex);

        // Walkable rooftop terrace + low cover parapet corners!
        m.slabs.add(new FloorSlab(hx - 0.15f, hz - 0.15f, hx + W + 0.15f, hz + D + 0.15f, h1, 0.22f, 11));
        m.walls.add(new WallBox(hx - 0.15f, h1, hz - 0.15f, hx + 2.2f, h1 + 0.85f, hz + 0.05f, 6));
        m.walls.add(new WallBox(hx + W - 2.2f, h1, hz + D - 0.05f, hx + W + 0.15f, h1 + 0.85f, hz + D + 0.15f, 6));

        if (extStairs) {
            // Exterior Factory/Shipyard staircase up onto the roof along East side!
            m.stairs.add(new StairRamp(hx + W + 0.15f, hz + 0.6f, hx + W + 1.95f, hz + D - 0.6f, 0f, h1, 0, 6));
        }
    }

    /** Elevated Sniper Watchtower ("Clock Tower" style) with climbable stairs & railings. */
    static void addWatchtower(MapDef m, float tx, float tz) {
        float h = 3.4f, S = 4.6f;
        // 4 sturdy corner steel/concrete legs
        m.walls.add(new WallBox(tx, 0f, tz, tx + 0.45f, h + 2.8f, tz + 0.45f, 6));
        m.walls.add(new WallBox(tx + S - 0.45f, 0f, tz, tx + S, h + 2.8f, tz + 0.45f, 6));
        m.walls.add(new WallBox(tx, 0f, tz + S - 0.45f, tx + 0.45f, h + 2.8f, tz + S, 6));
        m.walls.add(new WallBox(tx + S - 0.45f, 0f, tz + S - 0.45f, tx + S, h + 2.8f, tz + S, 6));

        // Walkable elevated platform + roof canopy
        m.slabs.add(new FloorSlab(tx, tz, tx + S, tz + S, h, 0.24f, 5));
        m.slabs.add(new FloorSlab(tx - 0.3f, tz - 0.3f, tx + S + 0.3f, tz + S + 0.3f, h + 2.8f, 0.22f, 11));

        // Waist-high sniper cover walls on North, West, South (East open for staircase!)
        m.walls.add(new WallBox(tx, h, tz, tx + S, h + 1.0f, tz + 0.22f, 3));
        m.walls.add(new WallBox(tx, h, tz + S - 0.22f, tx + S, h + 1.0f, tz + S, 3));
        m.walls.add(new WallBox(tx, h, tz, tx + 0.22f, h + 1.0f, tz + S, 3));

        // Climbable exterior staircase on East side
        m.stairs.add(new StairRamp(tx + S, tz + 0.5f, tx + S + 1.8f, tz + S - 0.5f, 0f, h, 1, 5));
    }

    private static void addPerimeterBoundary(MapDef m, float S) {
        float h = 4.2f, t = 0.6f;
        m.walls.add(new WallBox(0f, 0f, 0f, S, h, t, 6));
        m.walls.add(new WallBox(0f, 0f, S - t, S, h, S, 6));
        m.walls.add(new WallBox(0f, 0f, 0f, t, h, S, 6));
        m.walls.add(new WallBox(S - t, 0f, 0f, S, h, S, 6));
    }

    // ================================================================ MODE 0: CLASSIC BR (72x72m)
    // ================================================================ MODE 3: TRAINING GROUND (96x96m)
    /** Shooting lanes with distance markers, a 2-story house, ramps + parkour blocks, vehicles and gear racks. */
    private static MapDef buildTrainingGround() {
        MapDef m = new MapDef();
        float S = 96f;
        m.worldSize = S;
        m.training = true;
        addPerimeterBoundary(m, S);
        // concrete firing line + lane dividers
        m.slabs.add(new FloorSlab(8f, 8f, 40f, 14f, 0.25f, 0.25f, 6));
        for (float x = 10f; x <= 38.1f; x += 7f) m.walls.add(new WallBox(x - 0.12f, 0f, 14f, x + 0.12f, 1.1f, 20f, 6));
        // distance boards (10/25/50/75 m) - low walls targets stand behind
        float[] dist = {10f, 25f, 50f, 75f};
        for (float d : dist) m.walls.add(new WallBox(9f, 0f, 14f + d - 0.3f, 39f, 0.6f, 14f + d, 3));
        // practice house + watchtower
        addTwoStoryHouse(m, 58f, 14f, 10.5f, 9f, 1);
        addWatchtower(m, 74f, 40f);
        addRoofClimbHouse(m, 56f, 44f, 8.5f, 7.5f, 4, true);
        // ramps & parkour cubes
        m.stairs.add(new StairRamp(48f, 66f, 52f, 78f, 0f, 2.6f, 0, 6));
        m.slabs.add(new FloorSlab(48f, 78f, 56f, 84f, 2.6f, 2.6f, 6));
        float[][] cubes = {{60f, 70f, 1.0f}, {63f, 73f, 1.6f}, {66f, 70f, 2.2f}, {69f, 74f, 2.8f}, {72f, 70f, 1.2f}};
        for (float[] c : cubes) m.walls.add(new WallBox(c[0], 0f, c[1], c[0] + 2.2f, c[2], c[1] + 2.2f, 7));
        for (float[] c : cubes) m.slabs.add(new FloorSlab(c[0], c[1], c[0] + 2.2f, c[1] + 2.2f, c[2], 0.05f, 7));
        // roads
        m.roads.add(new RoadRect(44f, 4f, 50f, 92f, true));
        m.roads.add(new RoadRect(4f, 88f, 92f, 92f, false));
        // gear racks (respawning)
        int[] rack = {PK_USP_DUMMY, PK_SHOTGUN, PK_MP40, PK_SCAR, PK_AWM, PK_VEST, PK_HELMET, PK_MEDKIT, PK_GLOO, PK_AMMO};
        for (int i = 0; i < rack.length; i++) {
            if (rack[i] < 0) continue;
            m.pickups.add(new float[]{rack[i], 10f + i * 3f, 0.27f, 10f});
        }
        m.vehicles.add(new float[]{0, 47f, 30f, 0f});
        m.vehicles.add(new float[]{1, 47f, 50f, 0f});
        // target dummy spawns (x, y, z) - GameState places static dummies here
        for (int lane = 0; lane < 4; lane++) for (float d : dist) m.spawns.add(new float[]{12.5f + lane * 7f, 0f, 14f + d + 1.2f});
        m.playerX = 24f; m.playerY = 0.25f; m.playerZ = 11f; m.playerYaw = 0f;
        m.props.add(new EnvProp(0, 86f, 0f, 12f, 0.45f));
        m.props.add(new EnvProp(0, 88f, 0f, 30f, 0.45f));
        m.props.add(new EnvProp(1, 30f, 0f, 70f, 1.0f));
        m.props.add(new EnvProp(2, 40f, 0f, 60f, 0.7f));
        return m;
    }
    public static final int PK_USP_DUMMY = -1;

    private static MapDef buildClassicBermuda() {
        MapDef m = new MapDef();
        float S = 72f;
        m.worldSize = S;
        m.playerX = 35.5f;
        m.playerY = 0f;
        m.playerZ = 39.5f;
        m.playerYaw = 3.14f;

        addPerimeterBoundary(m, S);

        // Main Paved Crossroads (Bimasakti Strip style!) - perfect for driving Jeep & Pickup!
        m.roads.add(new RoadRect(32.5f, 1.0f, 38.5f, 71.0f, true));
        m.roads.add(new RoadRect(1.0f, 33.0f, 71.0f, 39.0f, false));

        // 1. NW "Pochinok" Yellow 2-Story House (x=10..19, z=10..18.5)
        addTwoStoryHouse(m, 10f, 10f, 9.0f, 8.5f, 1);

        // 2. Central-North "Peak Villa" Red-Brick 2-Story Mansion (x=42..52, z=9..18)
        addTwoStoryHouse(m, 42f, 9f, 10.0f, 9.0f, 4);

        // 3. SE "Cape Town" Coastal Blue 2-Story House (x=46..55.5, z=46..54.5)
        addTwoStoryHouse(m, 46f, 46f, 9.5f, 8.5f, 2);

        // 4. NE "Factory" Industrial Hall with Exterior Staircase to Walkable Roof! (x=54..64, z=21..30)
        addRoofClimbHouse(m, 54f, 21f, 9.5f, 8.5f, 3, true);
        // Shipping containers outside Factory
        m.walls.add(new WallBox(44f, 0f, 24f, 46.4f, 2.5f, 29.5f, 7));
        m.walls.add(new WallBox(48.5f, 0f, 25f, 50.9f, 2.5f, 30.5f, 3));

        // 5. SW "Garage & Fuel Station" with Roof Stairs (x=11..20, z=47..55)
        addRoofClimbHouse(m, 11f, 47f, 8.8f, 7.8f, 1, true);

        // 6. West "Clock Tower" Sniper Watchtower (x=22, z=23)
        addWatchtower(m, 21.5f, 22.5f);

        // 7. South-Central Village Hut (x=24..30.5, z=56..62.5)
        addRoofClimbHouse(m, 24f, 56f, 6.8f, 6.5f, 2, false);

        // Roadside tactical cover walls & container stacks
        m.walls.add(new WallBox(28.5f, 0f, 42f, 31.0f, 1.35f, 42.6f, 6));
        m.walls.add(new WallBox(40.5f, 0f, 29.5f, 43.2f, 1.35f, 30.1f, 6));
        m.walls.add(new WallBox(40.5f, 0f, 42.5f, 41.1f, 1.35f, 45.5f, 6));

        // Lush Bermuda Trees, Boulders, Crates & Fuel Drums across the Open World!
        float[][] trees = {
            {5.5f, 6.5f}, {26.5f, 7.5f}, {64.5f, 7.5f}, {6.5f, 25.5f},
            {66.5f, 15.5f}, {6.5f, 42.5f}, {7.5f, 63.5f}, {18.5f, 64.5f},
            {42.5f, 64.5f}, {63.5f, 62.5f}, {65.5f, 45.5f}, {28.5f, 16.5f},
            {59.5f, 54.5f}, {15.5f, 28.5f}
        };
        for (int i = 0; i < trees.length; i++) {
            m.props.add(new EnvProp(0, trees[i][0], 0f, trees[i][1], 0.45f));
        }
        float[][] rocks = {
            {8.5f, 31.5f}, {26.5f, 47.5f}, {58.5f, 13.5f}, {51.5f, 62.5f}, {62.5f, 40.5f}
        };
        for (int i = 0; i < rocks.length; i++) {
            m.props.add(new EnvProp(1, rocks[i][0], 0f, rocks[i][1], 0.75f));
        }
        float[][] crates = {
            {15.5f, 21.5f}, {30.5f, 29.5f}, {41.5f, 21.5f}, {24.5f, 42.5f},
            {52.5f, 41.5f}, {39.5f, 54.5f}
        };
        for (int i = 0; i < crates.length; i++) {
            m.props.add(new EnvProp(2, crates[i][0], 0f, crates[i][1], 0.42f));
        }
        m.props.add(new EnvProp(3, 21.5f, 0f, 49.5f, 0.35f));
        m.props.add(new EnvProp(3, 53.0f, 0f, 23.5f, 0.35f));

        // 2 Driveable 3D Vehicles! (0 = Tactical Open-Top 4x4 Jeep near Crossroads, 1 = Monster Pickup at Garage)
        m.vehicles.add(new float[]{0, 35.5f, 29.5f, 0f});
        m.vehicles.add(new float[]{1, 23.5f, 50.5f, 1.57f});

        // Rich Loot Spawns (Ground Floor, 2nd Floors, Rooftops, Watchtower & Crossroads!)
        m.pickups.add(new float[]{PK_SCAR,   15.5f, 3.0f, 14.5f}); // 2nd floor Pochinok house!
        m.pickups.add(new float[]{PK_VEST,   16.5f, 0.0f, 14.5f});
        m.pickups.add(new float[]{PK_MP40,   31.5f, 0.0f, 36.0f}); // Near player start!
        m.pickups.add(new float[]{PK_GLOO,   38.5f, 0.0f, 41.5f}); // Near player start!
        m.pickups.add(new float[]{PK_AWM,    23.8f, 3.4f, 24.8f}); // Top of Sniper Watchtower!
        m.pickups.add(new float[]{PK_HELMET, 47.5f, 3.0f, 13.5f}); // 2nd floor Peak Villa!
        m.pickups.add(new float[]{PK_SCAR,   46.5f, 0.0f, 13.5f});
        m.pickups.add(new float[]{PK_SHOTGUN,58.5f, 3.1f, 25.5f}); // Factory Roof!
        m.pickups.add(new float[]{PK_GLOO,   57.5f, 0.0f, 25.5f});
        m.pickups.add(new float[]{PK_MP40,   15.5f, 0.0f, 51.0f}); // Garage
        m.pickups.add(new float[]{PK_VEST,   15.5f, 3.1f, 51.0f}); // Garage roof
        m.pickups.add(new float[]{PK_SHOTGUN,51.0f, 3.0f, 50.5f}); // 2nd floor Cape Town house
        m.pickups.add(new float[]{PK_HELMET, 50.5f, 0.0f, 50.5f});
        m.pickups.add(new float[]{PK_AWM,    27.5f, 0.0f, 59.0f}); // South hut
        m.pickups.add(new float[]{PK_MEDKIT, 35.5f, 0.0f, 20.5f});
        m.pickups.add(new float[]{PK_MEDKIT, 20.5f, 0.0f, 36.0f});
        m.pickups.add(new float[]{PK_MEDKIT, 50.5f, 0.0f, 36.0f});
        m.pickups.add(new float[]{PK_MEDKIT, 35.5f, 0.0f, 54.5f});
        m.pickups.add(new float[]{PK_AMMO,   28.5f, 0.0f, 28.5f});
        m.pickups.add(new float[]{PK_AMMO,   43.5f, 0.0f, 43.5f});
        m.pickups.add(new float[]{PK_GLOO,   35.5f, 0.0f, 47.5f});

        // Wide Battle Royale Spawn Points across all sectors
        float[][] sp = {
            {7.5f, 12.5f}, {24.5f, 11.5f}, {35.5f, 8.5f}, {58.5f, 9.5f},
            {65.5f, 25.5f}, {64.5f, 42.5f}, {62.5f, 58.5f}, {48.5f, 64.5f},
            {35.5f, 65.5f}, {16.5f, 62.5f}, {7.5f, 52.5f}, {7.5f, 36.0f},
            {15.5f, 3.0f, 15.5f}, {47.5f, 3.0f, 14.5f}, {51.5f, 3.0f, 51.0f}, {58.5f, 3.1f, 24.5f}
        };
        for (int i = 0; i < sp.length; i++) {
            if (sp[i].length == 3) m.spawns.add(new float[]{sp[i][0], sp[i][1], sp[i][2]});
            else m.spawns.add(new float[]{sp[i][0], 0f, sp[i][1]});
        }
        return m;
    }

    // ================================================================ MODE 1: CLASH TDM ARENA (38x38m)
    private static MapDef buildClashArena() {
        MapDef m = new MapDef();
        float S = 38f;
        m.worldSize = S;
        m.playerX = 19f;
        m.playerY = 0f;
        m.playerZ = 33.5f;
        m.playerYaw = 3.14159f; // facing North toward enemy base!

        addPerimeterBoundary(m, S);
        m.roads.add(new RoadRect(16.0f, 1.0f, 22.0f, 37.0f, true));

        // South Blue 2-Story Base House & North Yellow 2-Story Enemy Base House!
        addTwoStoryHouse(m, 5.5f, 25.5f, 8.5f, 7.8f, 2);
        addTwoStoryHouse(m, 24.0f, 4.7f, 8.5f, 7.8f, 1);

        // East & West Climbable Sniper Roof Huts
        addRoofClimbHouse(m, 25.0f, 24.5f, 6.8f, 6.5f, 4, true);
        addRoofClimbHouse(m, 6.2f, 6.5f, 6.8f, 6.5f, 3, true);

        // Central Clash Container Yard & Cover Walls
        m.walls.add(new WallBox(13.2f, 0f, 17.5f, 15.8f, 2.5f, 21.5f, 7));
        m.walls.add(new WallBox(22.2f, 0f, 16.5f, 24.8f, 2.5f, 20.5f, 3));
        m.walls.add(new WallBox(17.2f, 0f, 18.6f, 20.8f, 1.35f, 19.4f, 6));
        m.props.add(new EnvProp(2, 11.5f, 0f, 19.0f, 0.42f));
        m.props.add(new EnvProp(2, 26.5f, 0f, 19.0f, 0.42f));
        m.props.add(new EnvProp(3, 18.5f, 0f, 14.5f, 0.35f));
        m.props.add(new EnvProp(3, 19.5f, 0f, 23.5f, 0.35f));
        m.props.add(new EnvProp(0, 4.0f, 0f, 19.0f, 0.45f));
        m.props.add(new EnvProp(0, 34.0f, 0f, 19.0f, 0.45f));

        // Power Weapons & Gloo / Medkit Pickups in Arena
        m.pickups.add(new float[]{PK_AWM,    19.0f, 0.0f, 19.0f});
        m.pickups.add(new float[]{PK_SHOTGUN,10.0f, 3.0f, 29.5f});
        m.pickups.add(new float[]{PK_GLOO,   15.5f, 0.0f, 26.5f});
        m.pickups.add(new float[]{PK_GLOO,   22.5f, 0.0f, 26.5f});
        m.pickups.add(new float[]{PK_MEDKIT, 19.0f, 0.0f, 29.5f});
        m.pickups.add(new float[]{PK_MEDKIT,  9.5f, 0.0f, 19.0f});
        m.pickups.add(new float[]{PK_MEDKIT, 28.5f, 0.0f, 19.0f});
        m.pickups.add(new float[]{PK_VEST,   28.0f, 3.1f, 27.5f});
        m.pickups.add(new float[]{PK_AMMO,   19.0f, 0.0f, 25.0f});

        // Opposing TDM Spawns (North half + 2nd floor sniper perches)
        float[][] sp = {
            {19.0f, 0f, 4.5f}, {15.0f, 0f, 6.5f}, {23.0f, 0f, 6.5f},
            {28.5f, 3.0f, 8.5f}, {9.5f, 3.1f, 9.5f}, {33.5f, 0f, 12.5f}, {4.5f, 0f, 12.5f}
        };
        for (int i = 0; i < sp.length; i++) m.spawns.add(sp[i]);
        return m;
    }

    // ================================================================ MODE 2: SURVIVAL TOWN (54x54m)
    private static MapDef buildSurvivalTown() {
        MapDef m = new MapDef();
        float S = 54f;
        m.worldSize = S;
        m.playerX = 27.0f;
        m.playerY = 0f;
        m.playerZ = 27.0f;
        m.playerYaw = 0f;

        addPerimeterBoundary(m, S);
        m.roads.add(new RoadRect(24.5f, 1.0f, 29.5f, 53.0f, true));
        m.roads.add(new RoadRect(1.0f, 24.5f, 53.0f, 29.5f, false));

        addTwoStoryHouse(m, 8.0f, 8.0f, 9.0f, 8.5f, 1);
        addTwoStoryHouse(m, 36.5f, 36.5f, 9.0f, 8.5f, 2);
        addRoofClimbHouse(m, 36.5f, 9.0f, 8.5f, 7.5f, 4, true);
        addWatchtower(m, 11.0f, 37.5f);

        m.vehicles.add(new float[]{0, 27.0f, 21.0f, 0f});
        m.props.add(new EnvProp(0, 6.0f, 0f, 27.0f, 0.45f));
        m.props.add(new EnvProp(0, 48.0f, 0f, 27.0f, 0.45f));
        m.props.add(new EnvProp(2, 22.0f, 0f, 22.0f, 0.42f));
        m.props.add(new EnvProp(2, 32.0f, 0f, 32.0f, 0.42f));
        m.props.add(new EnvProp(3, 22.0f, 0f, 32.0f, 0.35f));

        m.pickups.add(new float[]{PK_MP40,   23.5f, 0.0f, 27.0f});
        m.pickups.add(new float[]{PK_SCAR,   13.0f, 3.0f, 12.5f});
        m.pickups.add(new float[]{PK_SHOTGUN,40.5f, 3.1f, 12.5f});
        m.pickups.add(new float[]{PK_AWM,    13.2f, 3.4f, 39.5f});
        m.pickups.add(new float[]{PK_GLOO,   30.5f, 0.0f, 27.0f});
        m.pickups.add(new float[]{PK_VEST,   41.0f, 3.0f, 40.5f});
        m.pickups.add(new float[]{PK_HELMET, 13.0f, 0.0f, 12.5f});
        m.pickups.add(new float[]{PK_MEDKIT, 27.0f, 0.0f, 15.0f});
        m.pickups.add(new float[]{PK_MEDKIT, 27.0f, 0.0f, 39.0f});
        m.pickups.add(new float[]{PK_AMMO,   18.0f, 0.0f, 27.0f});
        m.pickups.add(new float[]{PK_AMMO,   36.0f, 0.0f, 27.0f});

        float[][] sp = {
            {5.5f, 5.5f}, {27.0f, 4.5f}, {48.5f, 5.5f}, {48.5f, 27.0f},
            {48.5f, 48.5f}, {27.0f, 49.5f}, {5.5f, 48.5f}, {4.5f, 27.0f},
            {13.0f, 3.0f, 13.0f}, {41.0f, 3.0f, 41.0f}
        };
        for (int i = 0; i < sp.length; i++) {
            if (sp[i].length == 3) m.spawns.add(sp[i]);
            else m.spawns.add(new float[]{sp[i][0], 0f, sp[i][1]});
        }
        return m;
    }
}
