package com.godex.gxfps;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * GX DeadZone v6 - 100-player Battle Royale director for the 4 km island.
 *  - Cargo plane crosses the island on a random line; player & 99 bots jump along the route.
 *  - Freefall (dive / glide) -> parachute (auto-open at low altitude) -> landing.
 *  - BGMI-style shrinking zone phases with growing damage, airdrops with smoke, live kill feed.
 *  - Far bots run a cheap coarse simulation (roam / loot / rotate to zone / skirmish each other).
 * All methods run under the GameState lock.
 */
public final class BattleRoyale {

    public static final int TOTAL_PLAYERS = 100;
    public static final float PLANE_ALT = 420f;   // v8: lower flight over the 2 km map
    public static final float PLANE_SPEED = 62f;
    public static final float CHUTE_AUTO_AGL = 135f;

    private static final String[] NAMES = {
            "ShadowX", "NoobMaster", "RajVeer", "Ghost_07", "ViperYT", "KillerQueen", "Arjun_OP", "Scout99",
            "Mortal_Fan", "DesiSniper", "ZeroCool", "PinkPanther", "Thunder", "LoneWolf", "Kabir_X", "IronMan_IN",
            "Fury", "BlazeOP", "Rogue", "Hydra", "Spectre", "Nova", "Bullet", "Phantom", "Aryan_King", "Raptor",
            "Ninja_Kota", "Maverick", "Vortex", "Titan", "Cobra", "Dexter", "Stormy", "Blade", "Jaguar", "Falcon",
            "Rocky_B", "Ace_Pro", "Hunter", "Mamba", "Raven", "Panther", "Tornado", "Rahul_FF", "Wolfie", "Neon",
            "Sultan", "Shivaay", "Ronin", "Kraken"};

    public static final class Zone {
        public float cx, cz, r;            // current
        public float nx, nz, nr;           // next (white circle)
        public float sx, sz, sr;           // shrink start
        public int phase = -1;
        public float timer;                // seconds left in wait or shrink
        public boolean shrinking;
        public float dps;
    }

    public static final class Airdrop {
        public float x, y, z, vy;
        public boolean landed, opened;
        public float smoke;
    }

    public static final class FeedLine {
        public String text;
        public float life;
        public boolean player;
    }

    // phase table: {wait s, shrink s, radius m, dps}
    private static final float[][] PHASES = {
            // v8 BHARAT (2x2 km): tighter circles, faster pacing
            {65, 95, 600, 1}, {50, 70, 340, 2}, {40, 55, 190, 3}, {35, 45, 100, 5},
            {28, 35, 52, 8}, {22, 30, 25, 11}, {18, 25, 8, 14}, {15, 20, 0, 18}};

    public final GameState gs;
    public final Zone zone = new Zone();
    public final List<Airdrop> drops = new ArrayList<Airdrop>();
    public final List<FeedLine> feed = new ArrayList<FeedLine>();
    public float landT0 = 0.1f, landT1 = 0.9f;          // v8.1: route segment that is over land
    public float planeAx, planeAz, planeBx, planeBz, planeT;  // t: 0..1 along the route
    public boolean planeActive;
    public float planeX, planeY, planeZ, planeYaw;
    public float dropPlaneT = -1f;           // airdrop plane progress (-1 = none)
    public float dropAx, dropAz, dropBx, dropBz, dropTargetX, dropTargetZ;
    public boolean dropReleased;
    public float matchClock;
    public float chuteBlend;                 // 0..1 visual canopy deploy
    private Random rng = new Random();
    public boolean netClient;                // LAN client: bots/zone/airdrops come from the host

    public void seed(long seed) { rng = new Random(seed); }

    /** LAN client: host plane route + progress. */
    public void syncPlane(float ax, float az, float bx, float bz, float t) {
        planeAx = ax; planeAz = az; planeBx = bx; planeBz = bz;
        if (Math.abs(t - planeT) > 0.01f) planeT = t;
        planeYaw = (float) Math.atan2(bx - ax, bz - az);
    }

    /** LAN client: mirror host airdrops. */
    public void syncDrops(java.nio.ByteBuffer b, int n) {
        while (drops.size() > n) drops.remove(drops.size() - 1);
        for (int i = 0; i < n; i++) {
            Airdrop d = i < drops.size() ? drops.get(i) : null;
            if (d == null) { d = new Airdrop(); drops.add(d); }
            d.x = b.getFloat(); d.y = b.getFloat(); d.z = b.getFloat();
            int fl = b.get();
            boolean wasLanded = d.landed;
            d.landed = (fl & 1) != 0;
            d.opened = (fl & 2) != 0 || d.opened;
            if (d.landed && !wasLanded && gs.sound != null) gs.sound.playAirdropLand();
        }
    }
    private int nameSeq;
    private final int[] dropPhases = {1, 3, 5};
    private int nextDropIdx;

    public BattleRoyale(GameState gs) {
        this.gs = gs;
    }

    // ------------------------------------------------------------------ setup
    public void begin() {
        Level.MapDef m = gs.map;
        float S = m.worldSize;
        // v8.1: random route across the mainland - try several and keep the one with the most land under it,
        // then remember where it enters / leaves land so nobody is ever auto-ejected over the ocean.
        float ang = 0f, cx = S * 0.5f, cz = S * 0.5f, bestLand = -1f;
        for (int attempt = 0; attempt < 14; attempt++) {
            float a = rng.nextFloat() * 6.2832f;
            float x0 = S * (0.38f + rng.nextFloat() * 0.24f), z0 = S * (0.38f + rng.nextFloat() * 0.24f);
            if (m.big != null && !m.big.pois.isEmpty()) {
                BigMap.Poi pp = m.big.pois.get(rng.nextInt(m.big.pois.size()));
                if (!isLand(pp.x, pp.z)) continue;
                x0 = pp.x + (rng.nextFloat() - 0.5f) * 120f; z0 = pp.z + (rng.nextFloat() - 0.5f) * 120f;
            }
            float ddx = (float) Math.sin(a), ddz = (float) Math.cos(a), land = 0f;
            for (int k = 0; k <= 60; k++) {
                float tt = k / 60f, px = x0 + ddx * S * 0.75f * (tt * 2f - 1f), pz = z0 + ddz * S * 0.75f * (tt * 2f - 1f);
                if (isLand(px, pz)) land++;
            }
            if (land > bestLand) { bestLand = land; ang = a; cx = x0; cz = z0; }
        }
        float dx = (float) Math.sin(ang), dz = (float) Math.cos(ang);
        planeAx = cx - dx * S * 0.75f; planeAz = cz - dz * S * 0.75f;
        planeBx = cx + dx * S * 0.75f; planeBz = cz + dz * S * 0.75f;
        landT0 = 0.1f; landT1 = 0.9f;
        {
            int first = -1, last = -1;
            for (int k = 0; k <= 400; k++) {
                float tt = k / 400f;
                if (isLand(planeAx + (planeBx - planeAx) * tt, planeAz + (planeBz - planeAz) * tt)) { if (first < 0) first = k; last = k; }
            }
            if (first >= 0) {
                float len = (float) Math.hypot(planeBx - planeAx, planeBz - planeAz);
                float margin = 90f / len;                       // freefall drift forward ~= 90 m
                landT0 = Math.min(0.93f, first / 400f + margin * 0.3f);
                landT1 = Math.max(landT0 + 0.02f, Math.min(0.93f, last / 400f - margin));
            }
        }
        planeT = 0f;
        planeActive = true;
        planeYaw = (float) Math.atan2(dx, dz);
        matchClock = 0f;

        zone.cx = S * 0.5f; zone.cz = S * 0.5f; zone.r = S * 0.72f;
        zone.phase = -1;
        zone.timer = 95f;                // first circle is revealed after landing time
        zone.shrinking = false;
        zone.dps = 0f;
        pickNextCircle(PHASES[0][2]);

        drops.clear();
        feed.clear();
        nextDropIdx = 0;
        dropPlaneT = -1f;

        gs.airPhase = GameState.AIR_PLANE;
        gs.enemies.clear();
        nameSeq = rng.nextInt(NAMES.length);
        int humans = gs.lanMatch ? gs.lan.playerCount() : 1;
        for (int i = 0; i < TOTAL_PLAYERS - humans; i++) gs.enemies.add(makeBot(i));
        if (netClient) gs.enemies.clear();
        gs.brAlive = TOTAL_PLAYERS;
        placePlayerInPlane();
        if (GameState.qaX >= 0f && !gs.lanMatch) {
            gs.airPhase = GameState.AIR_NONE;
            gs.posX = GameState.qaX; gs.posZ = GameState.qaZ; gs.posY = gs.groundY(gs.posX, gs.posZ);
            gs.onGround = true; gs.pitch = -0.1f; gs.yaw = gs.bodyYaw = GameState.qaYaw;
            if (GameState.qaGems) {
                int[] gv = {45, 90, 180, 400};
                for (int k = 0; k < 4; k++) {
                    GameState.Pickup p = new GameState.Pickup();
                    p.type = Level.PK_COIN; p.value = gv[k];
                    float side = (k - 1.5f) * 1.1f;
                    p.x = gs.posX + (float) Math.sin(gs.yaw) * 3.2f + (float) Math.cos(gs.yaw) * side;
                    p.z = gs.posZ + (float) Math.cos(gs.yaw) * 3.2f - (float) Math.sin(gs.yaw) * side;
                    p.y = gs.groundY(p.x, p.z); p.spin = k;
                    gs.pickups.add(p);
                }
            }
            if (GameState.qaChute) { gs.posY += 220f; gs.onGround = false; gs.airPhase = GameState.AIR_CHUTE; chuteBlend = 1f; gs.pitch = 0.25f; }
            if (GameState.qaVeh >= 0) {
                float fx = (float) Math.sin(gs.yaw), fz = (float) Math.cos(gs.yaw), rx = (float) Math.cos(gs.yaw), rz = -(float) Math.sin(gs.yaw);
                for (int t = 0; t < VehicleTypes.COUNT; t++) {
                    GameState.Vehicle v = new GameState.Vehicle();
                    v.type = t;
                    boolean mine = t == VehicleTypes.clampType(GameState.qaVeh);
                    float off = mine ? 0f : 9f + (t % 5) * 6.5f;
                    float row = mine ? 0f : 10f + (t / 5) * 13f;
                    v.x = gs.posX + fx * row - rx * off; v.z = gs.posZ + fz * row - rz * off;
                    v.yaw = gs.yaw + (mine ? 0f : 1.2f); v.y = gs.groundY(v.x, v.z);
                    v.hp = v.maxHp = VehicleTypes.HP[t];
                    gs.vehicles.add(v);
                    if (mine) gs.drivingVehicle = v;
                }
            }
        }
    }

    private GameState.Enemy makeBot(int i) {
        GameState.Enemy e = new GameState.Enemy();
        e.name = NAMES[(nameSeq + i) % NAMES.length] + (i >= NAMES.length ? String.valueOf(10 + i) : "");
        int r = rng.nextInt(100);
        if (r < 34) { e.type = 0; e.weaponType = GameState.W_MP40; e.maxHp = 100f; e.baseSpeed = 4.4f; }
        else if (r < 70) { e.type = 1; e.weaponType = GameState.W_SCAR; e.maxHp = 100f; e.baseSpeed = 4.1f; }
        else if (r < 88) { e.type = 2; e.weaponType = GameState.W_SHOTGUN; e.maxHp = 100f; e.baseSpeed = 4.0f; }
        else { e.type = 3; e.weaponType = GameState.W_SCAR; e.maxHp = 115f; e.baseSpeed = 4.2f; }
        e.hp = e.maxHp;
        e.airPhase = GameState.AIR_PLANE;
        // bots jump spread along the route, biased to the middle
        float u = rng.nextFloat();
        e.jumpAt = landT0 + (landT1 - landT0) * (0.5f + (u - 0.5f) * Math.abs(u - 0.5f) * 2f);
        // choose a landing POI near the route (closer = more likely), hot drops get crowded
        BigMap.Poi best = null;
        float bestScore = 1e9f;
        for (int k = 0; k < 4; k++) {
            BigMap.Poi p = gs.map.big.pois.get(rng.nextInt(gs.map.big.pois.size()));
            float d = distToRoute(p.x, p.z);
            float score = d + rng.nextFloat() * 500f - (p.kind.equals("military") || p.kind.equals("city") ? 250f : 0f);
            if (score < bestScore) { bestScore = score; best = p; }
        }
        float a = rng.nextFloat() * 6.2832f, rr = (float) Math.sqrt(rng.nextFloat()) * best.r * 1.2f;
        e.roamX = best.x + (float) Math.sin(a) * rr;
        e.roamZ = best.z + (float) Math.cos(a) * rr;
        e.reaction = 0.6f + rng.nextFloat() * 0.8f;
        e.animPhase = rng.nextFloat() * 6.28f;
        e.strafeSign = rng.nextBoolean() ? 1f : -1f;
        e.strafeTimer = 1.5f;
        e.attackCd = 1f;
        e.x = planeAx; e.z = planeAz; e.y = PLANE_ALT;
        return e;
    }

    private BigMap.Poi autoPoi;
    private float autoPoiT;

    /** Nearest city on land (prefers cities ahead of the current drift so the glide looks natural). */
    private BigMap.Poi nearestLandPoi(float x, float z) {
        if (gs.map.big == null) return null;
        BigMap.Poi best = null;
        float bd = 1e18f;
        for (int i = 0; i < gs.map.big.pois.size(); i++) {
            BigMap.Poi p = gs.map.big.pois.get(i);
            if (!isLand(p.x, p.z)) continue;
            float dx = p.x - x, dz = p.z - z, d = dx * dx + dz * dz;
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    private boolean isLand(float x, float z) {
        float S = gs.map.worldSize;
        if (x < 20f || z < 20f || x > S - 20f || z > S - 20f) return false;
        return gs.map.terrain == null || gs.map.terrain.height(x, z) > 1.5f;
    }

    private float distToRoute(float x, float z) {
        float vx = planeBx - planeAx, vz = planeBz - planeAz;
        float t = ((x - planeAx) * vx + (z - planeAz) * vz) / (vx * vx + vz * vz);
        t = Math.max(0.1f, Math.min(0.9f, t));
        float px = planeAx + vx * t, pz = planeAz + vz * t;
        return (float) Math.hypot(x - px, z - pz);
    }

    private void placePlayerInPlane() {
        gs.posX = planeAx; gs.posZ = planeAz; gs.posY = PLANE_ALT;
        gs.velX = gs.velY = gs.velZ = 0f;
        gs.yaw = planeYaw;
        gs.bodyYaw = planeYaw;
        gs.pitch = -0.25f;
        gs.onGround = false;
    }

    // ------------------------------------------------------------------ per-frame
    public void update(float dt) {
        matchClock += dt;
        updatePlane(dt);
        updatePlayerAir(dt);
        if (!netClient) updateAirborneBots(dt);
        updateZone(dt);
        if (!netClient) updateAirdrops(dt);
        else for (int i = 0; i < drops.size(); i++) if (drops.get(i).landed) drops.get(i).smoke += dt;
        for (int i = feed.size() - 1; i >= 0; i--) {
            feed.get(i).life -= dt;
            if (feed.get(i).life <= 0f) feed.remove(i);
        }
        if (netClient) return;               // host decides the winner
        // alive count & win condition
        int alive = gs.screen == GameState.SCREEN_PLAYING ? 1 : 0;
        if (gs.lanMatch) {
            int aliveBots = 0;
            for (int i = 0; i < gs.enemies.size(); i++) { GameState.Enemy e = gs.enemies.get(i); if (e.alive && !e.remote) aliveBots++; }
            int aliveHumans = (gs.hp > 0 && gs.screen == GameState.SCREEN_PLAYING) ? 1 : 0;
            for (int i = 0; i < gs.lan.peers.size(); i++) if (gs.lan.peers.get(i).alive) aliveHumans++;
            gs.brAlive = aliveBots + aliveHumans;
            if (matchClock > 5f && aliveBots == 0 && aliveHumans > 0) gs.lan.endMatch(0);
            else if (matchClock > 5f && aliveHumans == 0 && gs.screen != GameState.SCREEN_PLAYING) { /* squad wiped */ }
            return;
        }
        for (int i = 0; i < gs.enemies.size(); i++) if (gs.enemies.get(i).alive) alive++;
        gs.brAlive = alive;
        if (alive <= 1 && gs.screen == GameState.SCREEN_PLAYING && gs.hp > 0 && matchClock > 5f) gs.triggerBravoWin();
    }

    private void updatePlane(float dt) {
        if (!planeActive) return;
        float len = (float) Math.hypot(planeBx - planeAx, planeBz - planeAz);
        planeT += PLANE_SPEED * dt / len;
        planeX = planeAx + (planeBx - planeAx) * planeT;
        planeZ = planeAz + (planeBz - planeAz) * planeT;
        planeY = PLANE_ALT;
        if (gs.airPhase == GameState.AIR_PLANE) {
            gs.posX = planeX; gs.posY = planeY - 2f; gs.posZ = planeZ;
            // force-eject at the end of the island
            if (planeT > landT1) { jump(); gs.showBanner("AUTO-JUMP  \u2022  LAST LAND ON ROUTE"); }
        }
        if (planeT >= 1.05f) planeActive = false;
    }

    /** Player pressed JUMP while in the plane. */
    public void jump() {
        if (gs.airPhase != GameState.AIR_PLANE) return;
        gs.airPhase = GameState.AIR_FREEFALL;
        autoPoi = null; autoPoiT = 0f;
        gs.posX = planeX; gs.posY = planeY - 4f; gs.posZ = planeZ;
        float s = PLANE_SPEED * 0.35f;
        gs.velX = (float) Math.sin(planeYaw) * s;
        gs.velZ = (float) Math.cos(planeYaw) * s;
        gs.velY = -6f;
        gs.pitch = -0.55f;
        gs.showBanner("FREEFALL  \u2022  PUSH FORWARD TO DIVE");
        if (gs.sound != null) gs.sound.startWind();
    }

    /** Player pressed the parachute button (or auto-open). */
    public void openChute() {
        if (gs.airPhase != GameState.AIR_FREEFALL) return;
        gs.airPhase = GameState.AIR_CHUTE;
        gs.velY = Math.max(gs.velY, -12f);
        if (gs.sound != null) gs.sound.playChuteOpen();
    }

    public float playerAGL() {
        return gs.posY - gs.groundY(gs.posX, gs.posZ);
    }

    private void updatePlayerAir(float dt) {
        if (gs.airPhase == GameState.AIR_FREEFALL || gs.airPhase == GameState.AIR_CHUTE) {
            boolean chute = gs.airPhase == GameState.AIR_CHUTE;
            chuteBlend += ((chute ? 1f : 0f) - chuteBlend) * Math.min(1f, dt * 3f);
            float jx = gs.moveJoyX, jy = gs.moveJoyY;
            float fwd = Math.max(-1f, Math.min(1f, jy));
            float fx = (float) Math.sin(gs.yaw), fz = (float) Math.cos(gs.yaw);
            float rx = -(float) Math.cos(gs.yaw), rz = (float) Math.sin(gs.yaw);   // screen-right
            float hTarget, vTarget;
            if (!chute) {
                // dive: steeper + faster vertical; glide: slower drop + more travel
                float dive = Math.max(0f, fwd) * Math.max(0f, Math.min(1f, -gs.pitch * 1.6f));
                hTarget = 14f + Math.max(0f, fwd) * 24f - dive * 10f;
                vTarget = -(38f + dive * 30f - Math.max(0f, fwd) * 4f);
                if (fwd < 0f) { hTarget = 9f; vTarget = -34f; }
            } else {
                hTarget = 7f + Math.max(0f, fwd) * 7f;
                vTarget = -(6.2f + Math.max(0f, fwd) * 3.0f);
                if (fwd < 0f) { hTarget = 3f; vTarget = -5.0f; }
            }
            float wx = (fx * Math.max(0.25f, fwd) + rx * jx * 0.6f), wz = (fz * Math.max(0.25f, fwd) + rz * jx * 0.6f);
            // v8.1 auto-glide: with no stick input the player drifts toward the nearest city instead of out to sea
            if (Math.abs(jx) < 0.12f && Math.abs(jy) < 0.12f) {
                if (autoPoi == null || autoPoiT <= 0f) { autoPoi = nearestLandPoi(gs.posX, gs.posZ); autoPoiT = 3f; }
                autoPoiT -= dt;
                if (autoPoi != null) {
                    float ax = autoPoi.x - gs.posX, az = autoPoi.z - gs.posZ, ad = (float) Math.hypot(ax, az);
                    if (ad > 12f) { wx = ax / ad; wz = az / ad; if (ad < 60f) hTarget *= ad / 60f; }
                    else { wx = 0f; wz = 0f; }
                }
            }
            float wl = (float) Math.hypot(wx, wz);
            if (wl > 1e-3f) { wx /= wl; wz /= wl; }
            float resp = chute ? 1.6f : 1.2f;
            gs.velX += (wx * hTarget - gs.velX) * Math.min(1f, dt * resp);
            gs.velZ += (wz * hTarget - gs.velZ) * Math.min(1f, dt * resp);
            gs.velY += (vTarget - gs.velY) * Math.min(1f, dt * (chute ? 1.8f : 0.9f));
            gs.posX += gs.velX * dt;
            gs.posZ += gs.velZ * dt;
            gs.posY += gs.velY * dt;
            float S = gs.map.worldSize;
            gs.posX = Math.max(20f, Math.min(S - 20f, gs.posX));
            gs.posZ = Math.max(20f, Math.min(S - 20f, gs.posZ));
            gs.bodyYaw += GameState.wrapAngle((float) Math.atan2(gs.velX, gs.velZ) - gs.bodyYaw) * Math.min(1f, dt * 3f);
            gs.playerAnimPhase += dt * 3f;
            float agl = playerAGL();
            if (!chute && agl < CHUTE_AUTO_AGL) openChute();
            float sup = gs.computeSupportY(gs.posX, gs.posY, gs.posZ, false);
            if (gs.posY <= sup + 0.05f) {
                gs.posY = sup;
                gs.velY = 0f;
                gs.velX *= 0.3f; gs.velZ *= 0.3f;
                gs.airPhase = GameState.AIR_NONE;
                gs.onGround = true;
                gs.fallPeakY = gs.posY;
                chuteBlend = 0f;
                if (gs.sound != null) { gs.sound.stopWind(); gs.sound.playLand(); }
                gs.showBanner("LANDED  \u2022  LOOT UP!");
            }
        } else {
            chuteBlend = Math.max(0f, chuteBlend - dt * 3f);
        }
    }

    private void updateAirborneBots(float dt) {
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.alive || e.airPhase == GameState.AIR_NONE) continue;
            if (e.airPhase == GameState.AIR_PLANE) {
                e.x = planeX; e.z = planeZ; e.y = planeY;
                if (planeT >= e.jumpAt) { e.airPhase = GameState.AIR_FREEFALL; e.vy = -8f; e.y = planeY - 4f; }
                continue;
            }
            float dx = e.roamX - e.x, dz = e.roamZ - e.z;
            float d = (float) Math.hypot(dx, dz);
            float gy = gs.groundY(e.x, e.z);
            float agl = e.y - gy;
            boolean chute = e.airPhase == GameState.AIR_CHUTE;
            float h = chute ? 11f : 32f;
            float vT = chute ? -5.5f : -48f;
            // dive when the target is close below, glide when far
            if (!chute && d < agl * 0.6f) vT = -62f;
            e.vy += (vT - e.vy) * Math.min(1f, dt * 1.2f);
            float step = Math.min(d, h * dt);
            if (d > 0.5f) { e.vx = dx / d * h; e.vz = dz / d * h; e.x += dx / d * step; e.z += dz / d * step; }
            e.y += e.vy * dt;
            e.yaw = (float) Math.atan2(dx, dz);
            e.visualY = e.y;
            e.speedBlend = 0f;
            e.animPhase += dt * 3f;
            if (!chute && agl < CHUTE_AUTO_AGL * (0.8f + (i % 5) * 0.08f)) e.airPhase = GameState.AIR_CHUTE;
            float sup = gs.computeSupportY(e.x, e.y, e.z, false);
            if (e.y <= sup + 0.05f) {
                e.y = sup; e.visualY = sup; e.vy = 0f; e.vx = e.vz = 0f;
                e.airPhase = GameState.AIR_NONE;
                e.roamTimer = 0f;
            }
        }
    }

    // ------------------------------------------------------------------ zone
    private void pickNextCircle(float nr) {
        float maxOff = Math.max(0f, zone.r - nr);
        for (int tries = 0; tries < 24; tries++) {
            float a = rng.nextFloat() * 6.2832f, d = (float) Math.sqrt(rng.nextFloat()) * maxOff * 0.85f;
            float x = zone.cx + (float) Math.sin(a) * d, z = zone.cz + (float) Math.cos(a) * d;
            // prefer land centres
            if (gs.map.terrain == null || gs.map.terrain.height(x, z) > 0.5f || tries == 23) {
                zone.nx = x; zone.nz = z; zone.nr = nr;
                return;
            }
        }
    }

    private void updateZone(float dt) {
        if (gs.airPhase == GameState.AIR_PLANE && planeT < 0.25f) return;
        zone.timer -= dt;
        if (netClient) {
            // host-authoritative; just mirror + apply damage
        } else if (zone.shrinking) {
            int ph = Math.max(0, zone.phase);
            float tot = PHASES[ph][1];
            float k = 1f - Math.max(0f, zone.timer) / tot;
            zone.cx = zone.sx + (zone.nx - zone.sx) * k;
            zone.cz = zone.sz + (zone.nz - zone.sz) * k;
            zone.r = zone.sr + (zone.nr - zone.sr) * k;
            if (zone.timer <= 0f) {
                zone.shrinking = false;
                if (ph + 1 < PHASES.length) {
                    zone.phase = ph + 1;
                    zone.timer = PHASES[ph + 1][0];
                    zone.dps = PHASES[ph][3];
                    pickNextCircle(PHASES[ph + 1][2]);
                    gs.showBanner("NEW SAFE ZONE MARKED  \u2022  " + (int) zone.timer + "s");
                    if (gs.sound != null) gs.sound.playZoneWarn();
                }
            }
        } else if (zone.timer <= 0f) {
            if (zone.phase < 0) {
                zone.phase = 0;
                zone.timer = PHASES[0][0];
                gs.showBanner("SAFE ZONE REVEALED  \u2022  CHECK THE MAP");
                if (gs.sound != null) gs.sound.playZoneWarn();
            } else {
                zone.shrinking = true;
                zone.sx = zone.cx; zone.sz = zone.cz; zone.sr = zone.r;
                zone.timer = PHASES[zone.phase][1];
                zone.dps = PHASES[zone.phase][3];
                gs.showBanner("THE BLUE ZONE IS SHRINKING!");
                if (gs.sound != null) gs.sound.playZoneWarn();
                if (nextDropIdx < dropPhases.length && zone.phase >= dropPhases[nextDropIdx]) { launchAirdrop(); nextDropIdx++; }
            }
        }
        // mirror into legacy GameState fields used by HUD / renderer
        gs.zoneCenterX = zone.cx; gs.zoneCenterZ = zone.cz; gs.zoneRadius = zone.r; gs.zoneTargetRadius = zone.nr;

        // player outside zone damage
        if (gs.airPhase == GameState.AIR_NONE) {
            float dx = gs.posX - zone.cx, dz = gs.posZ - zone.cz;
            gs.outsideZone = dx * dx + dz * dz > zone.r * zone.r;
            if (gs.outsideZone) {
                gs.zoneTickTimer -= dt;
                if (gs.zoneTickTimer <= 0f) {
                    gs.zoneTickTimer = 1f;
                    gs.applyEnvironmentDamage((int) Math.max(1f, zone.dps), "BLUE ZONE");
                }
            }
        } else gs.outsideZone = false;
    }

    public boolean insideZone(float x, float z, float margin) {
        float dx = x - zone.cx, dz = z - zone.cz;
        float r = Math.max(0f, zone.r - margin);
        return dx * dx + dz * dz < r * r;
    }

    // ------------------------------------------------------------------ coarse far-bot simulation
    /** Called by GameState.updateEnemies for bots far (>230 m) from the player. */
    public void coarseBot(GameState.Enemy e, float dt) {
        e.simTimer += dt;
        if (e.simTimer < 0.25f) return;
        float st = e.simTimer;
        e.simTimer = 0f;
        // zone damage
        if (!insideZone(e.x, e.z, 0f) && zone.phase >= 0) {
            e.hp -= Math.max(1f, zone.dps) * st;
            if (e.hp <= 0f) { killBot(e, null, "BLUE ZONE"); return; }
        }
        // goal: loot around landing POI for a while, then rotate inside the next circle
        e.roamTimer -= st;
        if (e.roamTimer <= 0f || Math.hypot(e.roamX - e.x, e.roamZ - e.z) < 4f) {
            e.roamTimer = 18f + rng.nextFloat() * 25f;
            float tx, tz;
            if (zone.phase < 0 && rng.nextFloat() < 0.7f) { tx = e.x + (rng.nextFloat() - 0.5f) * 90f; tz = e.z + (rng.nextFloat() - 0.5f) * 90f; }
            else {
                float a = rng.nextFloat() * 6.2832f, r = (float) Math.sqrt(rng.nextFloat()) * Math.max(10f, zone.nr * 0.85f);
                tx = zone.nx + (float) Math.sin(a) * r; tz = zone.nz + (float) Math.cos(a) * r;
            }
            if (gs.map.terrain == null || gs.map.terrain.height(tx, tz) > 0.2f) { e.roamX = tx; e.roamZ = tz; }
        }
        float dx = e.roamX - e.x, dz = e.roamZ - e.z;
        float d = (float) Math.hypot(dx, dz);
        if (d > 0.5f) {
            float sp = e.baseSpeed * 0.9f * st;
            float k = Math.min(1f, sp / d);
            e.x += dx * k; e.z += dz * k;
            e.yaw = (float) Math.atan2(dx, dz);
        }
        e.y = gs.computeSupportY(e.x, e.y + 0.5f, e.z, false);
        e.visualY = e.y;
        e.speedBlend = 0.6f;
        e.animPhase += st * 9f;
        // skirmishes with other far bots (thins the lobby over the match like real BR)
        e.fightCd -= st;
        if (e.fightCd <= 0f) {
            e.fightCd = 5f + rng.nextFloat() * 6f;
            float density = zone.phase < 0 ? 0.05f : 0.02f + zone.phase * 0.02f;
            for (int k = 0; k < 6; k++) {
                GameState.Enemy o = gs.enemies.get(rng.nextInt(gs.enemies.size()));
                if (o == e || !o.alive || o.airPhase != GameState.AIR_NONE) continue;
                float ox = o.x - e.x, oz = o.z - e.z;
                if (ox * ox + oz * oz < 70f * 70f && rng.nextFloat() < 0.35f + density) {
                    float pe = 0.5f + (e.type == 3 ? 0.1f : 0f) - (o.type == 3 ? 0.1f : 0f);
                    if (rng.nextFloat() < pe) { e.kills++; killBot(o, e, GameState.WEAPON_NAMES[e.weaponType]); }
                    else { o.kills++; killBot(e, o, GameState.WEAPON_NAMES[o.weaponType]); }
                    break;
                }
            }
        }
    }

    public void killBot(GameState.Enemy victim, GameState.Enemy killer, String how) {
        if (!victim.alive) return;
        victim.alive = false;
        victim.hp = 0f;
        victim.deathAnim = 0.001f;
        victim.deathTimer = 9f;
        String k = killer != null ? killer.name : how;
        addFeed(killer != null ? k + "  [" + how + "]  " + victim.name : victim.name + " died in the " + how.toLowerCase(), false);
    }

    public void addFeed(String text, boolean player) {
        FeedLine f = new FeedLine();
        f.text = text;
        f.life = 6f;
        f.player = player;
        feed.add(0, f);
        while (feed.size() > 5) feed.remove(feed.size() - 1);
    }

    // ------------------------------------------------------------------ airdrops
    private void launchAirdrop() {
        float a = rng.nextFloat() * 6.2832f, r = (float) Math.sqrt(rng.nextFloat()) * zone.nr * 0.7f;
        dropTargetX = zone.nx + (float) Math.sin(a) * r;
        dropTargetZ = zone.nz + (float) Math.cos(a) * r;
        float ang = rng.nextFloat() * 6.2832f, S = gs.map.worldSize;
        float dx = (float) Math.sin(ang), dz = (float) Math.cos(ang);
        dropAx = dropTargetX - dx * S * 0.6f; dropAz = dropTargetZ - dz * S * 0.6f;
        dropBx = dropTargetX + dx * S * 0.6f; dropBz = dropTargetZ + dz * S * 0.6f;
        dropPlaneT = 0f;
        dropReleased = false;
        gs.showBanner("AIRDROP INCOMING!");
        if (gs.sound != null) gs.sound.playZoneWarn();
    }

    /** v7: personal airdrop bought at a GX shop terminal. */
    public void callAirdrop(float x, float z) {
        dropTargetX = x; dropTargetZ = z;
        float ang = rng.nextFloat() * 6.2832f, S = gs.map.worldSize;
        float dx = (float) Math.sin(ang), dz = (float) Math.cos(ang);
        dropAx = x - dx * S * 0.35f; dropAz = z - dz * S * 0.35f;
        dropBx = x + dx * S * 0.35f; dropBz = z + dz * S * 0.35f;
        dropPlaneT = 0f;
        dropReleased = false;
        gs.showBanner("YOUR AIRDROP IS INBOUND!");
        if (gs.sound != null) gs.sound.playZoneWarn();
    }

    public float dropPlaneX() { return dropAx + (dropBx - dropAx) * dropPlaneT; }
    public float dropPlaneZ() { return dropAz + (dropBz - dropAz) * dropPlaneT; }

    private void updateAirdrops(float dt) {
        if (dropPlaneT >= 0f) {
            float len = (float) Math.hypot(dropBx - dropAx, dropBz - dropAz);
            dropPlaneT += 85f * dt / len;
            if (!dropReleased && dropPlaneT >= 0.5f) {
                dropReleased = true;
                Airdrop d = new Airdrop();
                d.x = dropTargetX; d.z = dropTargetZ; d.y = 300f; d.vy = -9f;
                drops.add(d);
            }
            if (dropPlaneT > 1.02f) dropPlaneT = -1f;
        }
        for (int i = 0; i < drops.size(); i++) {
            Airdrop d = drops.get(i);
            if (!d.landed) {
                d.y += d.vy * dt;
                float g = gs.computeSupportY(d.x, d.y, d.z, false);
                if (d.y <= g) {
                    d.y = g;
                    d.landed = true;
                    if (gs.sound != null) gs.sound.playAirdropLand();
                    gs.spawnBurst(d.x, d.y + 0.3f, d.z, 18, 0.75f, 0.68f, 0.55f);
                }
            } else {
                d.smoke += dt;
            }
        }
    }

    /** Player opened a crate: spawns premium loot around it. */
    public void openAirdrop(Airdrop d) {
        if (d.opened) return;
        d.opened = true;
        int[] loot = {Level.PK_AWM, Level.PK_SCAR, Level.PK_VEST, Level.PK_HELMET, Level.PK_MEDKIT, Level.PK_MEDKIT, Level.PK_AMMO, Level.PK_GLOO};
        for (int i = 0; i < loot.length; i++) {
            float a = i * 0.785f;
            GameState.Pickup p = new GameState.Pickup();
            p.type = loot[i];
            p.x = d.x + (float) Math.sin(a) * 1.4f;
            p.z = d.z + (float) Math.cos(a) * 1.4f;
            p.y = gs.computeSupportY(p.x, d.y + 0.5f, p.z, false);
            p.spin = i;
            p.premium = true;
            gs.pickups.add(p);
        }
        if (gs.sound != null) gs.sound.playCrateOpen();
        gs.showBanner("AIRDROP LOOTED  \u2022  LV.3 GEAR");
    }

    public Airdrop nearestClosedDrop(float x, float z, float r) {
        for (int i = 0; i < drops.size(); i++) {
            Airdrop d = drops.get(i);
            if (!d.landed || d.opened) continue;
            float dx = d.x - x, dz = d.z - z;
            if (dx * dx + dz * dz < r * r) return d;
        }
        return null;
    }
}
