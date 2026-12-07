package com.godex.gxfps;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Bharat Battle Royale v7 - two mythic Rakshas bosses.
 *
 * They awaken 2 minutes into an Erangel match at random places inside the safe zone, levitate
 * over the terrain wrapped in ember smoke, hunt the nearest fighter (player or bot), smash the
 * ground with their club (telegraphed), and leap-slam from range. Killing one showers coins and
 * Lv.3 gear. All state is touched under the GameState lock.
 */
public final class Rakshas {

    public static final int ROAM = 0, HUNT = 1, WINDUP = 2, SMASH = 3, LEAP = 4, DYING = 5;
    public static final float HEIGHT = 4.6f, RADIUS = 1.35f, AWAKEN_AT = 120f;
    public static final String[] NAMES = {"MAHA-RAKSHAS KUMBH", "RAKSHAS RAKTABEEJ"};

    public static final class Mon {
        public int id, state;
        public float x, y, z, yaw, vx, vy, vz;
        public float hp = 3200f, maxHp = 3200f;
        public float timer, stateT, bob, hurt, swing, roarT, leapCd, smashCd, deathT, aura;
        public float roarMax;              // v10: chest-beat window = first 2.4 s after a roar starts
        public float walkPh;               // v10: knuckle-walk gait phase
        public float tx, tz;               // roam target
        public int targetBot = -1;         // index into enemies, -1 = player
        public boolean alive = true;
        public float lx, lz, lt;           // leap origin + progress
        public float ltx, ltz;             // leap target
    }

    private final GameState gs;
    private final Random rng = new Random();
    public final List<Mon> mons = new ArrayList<Mon>();
    public boolean awakened;
    public float clock;
    public float warnT;                   // HUD flash when awakening
    public int killedByPlayer;

    public Rakshas(GameState gs) { this.gs = gs; }

    public boolean active() { return awakened && !mons.isEmpty(); }

    public void update(float dt) {
        clock += dt;
        if (warnT > 0f) warnT -= dt;
        if (!awakened && (clock >= AWAKEN_AT || (GameState.qaRak && clock >= 0.4f))) awaken();
        for (int i = mons.size() - 1; i >= 0; i--) {
            Mon m = mons.get(i);
            if (m.state == DYING) {
                m.deathT += dt;
                m.y -= dt * 0.9f;
                if (m.deathT > 4.5f) mons.remove(i);
                continue;
            }
            step(m, dt);
        }
    }

    private void awaken() {
        awakened = true;
        warnT = 5f;
        float S = gs.map.worldSize;
        float cx = gs.zoneCenterX, cz = gs.zoneCenterZ, r = Math.max(250f, gs.zoneRadius * 0.75f);
        if (gs.br != null) { cx = gs.br.zone.cx; cz = gs.br.zone.cz; r = Math.max(250f, gs.br.zone.r * 0.7f); }
        for (int k = 0; k < 2; k++) {
            Mon m = new Mon();
            m.id = k;
            for (int tries = 0; tries < 60; tries++) {
                float a = rng.nextFloat() * 6.283f, d = (float) Math.sqrt(rng.nextFloat()) * r;
                float x = cx + (float) Math.sin(a) * d, z = cz + (float) Math.cos(a) * d;
                if (x < 60f || z < 60f || x > S - 60f || z > S - 60f) continue;
                if (gs.inWater(x, z)) continue;
                float pd = (float) Math.hypot(x - gs.posX, z - gs.posZ);
                if (pd < 140f && tries < 50) continue;     // never spawn on top of the player
                m.x = x; m.z = z;
                break;
            }
            if (GameState.qaRak && k == 0) { m.x = gs.posX + (float) Math.sin(gs.yaw) * 17f; m.z = gs.posZ + (float) Math.cos(gs.yaw) * 17f; }
            m.y = gs.groundY(m.x, m.z) + 0.6f;
            m.yaw = rng.nextFloat() * 6.283f;
            m.tx = m.x; m.tz = m.z;
            m.bob = k * 2.1f;
            m.leapCd = 4f + k * 2f;
            mons.add(m);
        }
        gs.showBanner("\u26A0 2 RAKSHAS HAVE AWAKENED IN BHARAT!");
        if (gs.sound != null) { gs.sound.playZoneWarn(); gs.sound.playRoar(0f); }
    }

    // ------------------------------------------------------------------ AI
    private void step(Mon m, float dt) {
        m.stateT += dt;
        m.bob += dt;
        m.walkPh += dt * (0.8f + (float) Math.sqrt(m.vx * m.vx + m.vz * m.vz) * 0.55f);
        if (m.hurt > 0f) m.hurt -= dt;
        if (m.smashCd > 0f) m.smashCd -= dt;
        if (m.leapCd > 0f) m.leapCd -= dt;
        m.roarT -= dt;

        // ---- target selection (player preferred when close)
        float px = gs.posX, pz = gs.posZ;
        boolean playerOk = gs.hp > 0 && gs.airPhase == GameState.AIR_NONE;
        float pd = playerOk ? (float) Math.hypot(px - m.x, pz - m.z) : 1e9f;
        int bestBot = -1;
        float bd = 70f;
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.alive || e.airPhase != GameState.AIR_NONE) continue;
            float d = Math.abs(e.x - m.x) + Math.abs(e.z - m.z);
            if (d < bd) { bd = d; bestBot = i; }
        }
        float tgx, tgz, tgy, td;
        if (pd < 170f && (pd < bd * 1.6f || bestBot < 0)) {
            m.targetBot = -1; tgx = px; tgz = pz; tgy = gs.posY; td = pd;
        } else if (bestBot >= 0) {
            GameState.Enemy e = gs.enemies.get(bestBot);
            m.targetBot = bestBot; tgx = e.x; tgz = e.z; tgy = e.y; td = (float) Math.hypot(e.x - m.x, e.z - m.z);
        } else {
            m.targetBot = -2; tgx = m.tx; tgz = m.tz; tgy = m.y; td = 1e9f;
        }

        switch (m.state) {
            case ROAM:
            case HUNT: {
                boolean hunting = m.targetBot != -2 && td < 170f;
                m.state = hunting ? HUNT : ROAM;
                if (!hunting) {
                    if (Math.hypot(m.tx - m.x, m.tz - m.z) < 8f || m.stateT > 25f) {
                        float a = rng.nextFloat() * 6.283f;
                        m.tx = clampW(m.x + (float) Math.sin(a) * 160f);
                        m.tz = clampW(m.z + (float) Math.cos(a) * 160f);
                        m.stateT = 0f;
                    }
                    tgx = m.tx; tgz = m.tz;
                }
                float dx = tgx - m.x, dz = tgz - m.z, d = (float) Math.sqrt(dx * dx + dz * dz) + 1e-4f;
                float want = (float) Math.atan2(dx, dz);
                m.yaw += wrap(want - m.yaw) * Math.min(1f, dt * 3.2f);
                float spd = hunting ? (td > 40f ? 9.5f : 6.5f) : 4.0f;
                if (hunting && td < 4.8f) spd = 0f;
                float mx = dx / d * spd * dt, mz = dz / d * spd * dt;
                moveHover(m, mx, mz, dt);
                if (hunting && td < 6.0f && m.smashCd <= 0f) { m.state = WINDUP; m.stateT = 0f; }
                else if (hunting && td > 14f && td < 42f && m.leapCd <= 0f) startLeap(m, tgx, tgz);
                if (hunting && m.roarT <= 0f) {
                    m.roarT = 9f + rng.nextFloat() * 6f;
                    m.roarMax = m.roarT;
                    if (gs.sound != null) gs.sound.playRoar((float) Math.hypot(gs.posX - m.x, gs.posZ - m.z));
                }
                break;
            }
            case WINDUP: {
                // raise the club (telegraph 0.75 s), keep facing the target
                float want = (float) Math.atan2(tgx - m.x, tgz - m.z);
                m.yaw += wrap(want - m.yaw) * Math.min(1f, dt * 5f);
                m.swing = Math.min(1f, m.stateT / 0.75f);
                moveHover(m, 0f, 0f, dt);
                if (m.stateT >= 0.75f) { m.state = SMASH; m.stateT = 0f; smashImpact(m, 6.2f, 42f); }
                break;
            }
            case SMASH: {
                m.swing = Math.max(-0.6f, 1f - m.stateT * 9f);
                moveHover(m, 0f, 0f, dt);
                if (m.stateT > 0.7f) { m.state = HUNT; m.stateT = 0f; m.swing = 0f; m.smashCd = 2.2f; }
                break;
            }
            case LEAP: {
                m.lt += dt / 1.15f;
                float t = Math.min(1f, m.lt);
                float e = t * t * (3f - 2f * t);
                m.x = m.lx + (m.ltx - m.lx) * e;
                m.z = m.lz + (m.ltz - m.lz) * e;
                float g = gs.groundY(m.x, m.z) + 0.6f;
                m.y = g + (float) Math.sin(t * Math.PI) * 18f;
                m.swing = t < 0.7f ? Math.min(1f, t * 2f) : 1f - (t - 0.7f) * 5f;
                if (t >= 1f) { m.state = HUNT; m.stateT = 0f; m.leapCd = 7f + rng.nextFloat() * 4f; smashImpact(m, 8.5f, 34f); }
                break;
            }
        }
        // ember aura particles
        m.aura += dt;
        if (m.aura > 0.09f && gs.particles.size() < 900) {
            m.aura = 0f;
            float distP = Math.abs(m.x - gs.posX) + Math.abs(m.z - gs.posZ);
            if (distP < 260f) {
                GameState.Particle pt = new GameState.Particle();
                float a = rng.nextFloat() * 6.283f;
                pt.x = m.x + (float) Math.sin(a) * 1.3f; pt.z = m.z + (float) Math.cos(a) * 1.3f; pt.y = m.y + 0.2f;
                pt.vx = (rng.nextFloat() - 0.5f) * 0.8f; pt.vz = (rng.nextFloat() - 0.5f) * 0.8f; pt.vy = 1.2f + rng.nextFloat() * 1.6f;
                pt.maxLife = pt.life = 0.9f + rng.nextFloat() * 0.7f;
                pt.size = 0.22f + rng.nextFloat() * 0.25f;
                boolean ember = rng.nextFloat() < 0.45f;
                pt.r = ember ? 1f : 0.35f; pt.g = ember ? 0.35f : 0.05f; pt.b = ember ? 0.05f : 0.12f;
                gs.particles.add(pt);
            }
        }
    }

    private void startLeap(Mon m, float tx, float tz) {
        m.state = LEAP; m.stateT = 0f; m.lt = 0f;
        m.lx = m.x; m.lz = m.z;
        float dx = tx - m.x, dz = tz - m.z, d = (float) Math.sqrt(dx * dx + dz * dz);
        float stop = Math.max(0f, d - 3.5f) / Math.max(0.01f, d);
        m.ltx = m.x + dx * stop; m.ltz = m.z + dz * stop;
        if (gs.sound != null) gs.sound.playRoar((float) Math.hypot(gs.posX - m.x, gs.posZ - m.z));
    }

    /** Levitate over the ground; rise over buildings instead of getting stuck. */
    private void moveHover(Mon m, float mx, float mz, float dt) {
        float nx = clampW(m.x + mx), nz = clampW(m.z + mz);
        float g = gs.groundY(nx, nz);
        float hover = g + 0.6f + (float) Math.sin(m.bob * 1.6f) * 0.25f;
        boolean blocked = (mx != 0f || mz != 0f) && gs.collides3D(nx, m.y + 0.6f, nz, RADIUS * 0.8f, 2.4f, null);
        if (blocked) {
            m.y += 7f * dt;                         // float up and over the obstacle
            if (m.y - g > 14f) { m.x = nx; m.z = nz; }
        } else {
            m.x = nx; m.z = nz;
            float roof = gs.computeSupportY(m.x, m.y + 0.5f, m.z, false);
            float base = Math.max(hover, roof + 0.6f);
            m.y += (base - m.y) * Math.min(1f, dt * 3.5f);
        }
        if (gs.inWater(m.x, m.z)) m.y = Math.max(m.y, GameState.SWIM_Y + 0.8f);
    }

    private void smashImpact(Mon m, float radius, float dmg) {
        float fx = (float) Math.sin(m.yaw), fz = (float) Math.cos(m.yaw);
        float hx = m.x + fx * 2.6f, hz = m.z + fz * 2.6f, hy = gs.groundY(hx, hz);
        // player
        float dpx = gs.posX - hx, dpz = gs.posZ - hz;
        float dp = (float) Math.sqrt(dpx * dpx + dpz * dpz);
        if (dp < radius && Math.abs(gs.posY - hy) < 4f && gs.airPhase == GameState.AIR_NONE) {
            float k = 1f - dp / radius * 0.6f;
            if (gs.drivingVehicle != null) gs.drivingVehicle.hp -= 320f * k;
            gs.rakshasHitPlayer(Math.round(dmg * k), dpx / Math.max(0.1f, dp), dpz / Math.max(0.1f, dp));
        }
        // bots
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.alive) continue;
            float dx = e.x - hx, dz = e.z - hz;
            if (dx * dx + dz * dz < radius * radius) {
                e.hp -= dmg * 2.5f;
                e.hurtFlash = 0.2f;
                if (e.hp <= 0f) {
                    if (gs.br != null) gs.br.killBot(e, null, "Rakshas fury");
                    else { e.alive = false; e.deathTimer = 1.5f; }
                }
            }
        }
        // parked vehicles get tossed
        for (int i = 0; i < gs.vehicles.size(); i++) {
            GameState.Vehicle v = gs.vehicles.get(i);
            float dx = v.x - hx, dz = v.z - hz;
            if (dx * dx + dz * dz < (radius + 1.5f) * (radius + 1.5f) && v != gs.drivingVehicle) v.hp -= 200f;
        }
        // shield walls crumble
        for (int i = 0; i < gs.glooWalls.size(); i++) {
            GameState.GlooWall gw = gs.glooWalls.get(i);
            float dx = gw.x - hx, dz = gw.z - hz;
            if (dx * dx + dz * dz < radius * radius) { gw.hp -= 160f; gw.hitFlash = 0.25f; }
        }
        gs.spawnBurst(hx, hy + 0.2f, hz, 26, 0.55f, 0.42f, 0.30f);
        gs.spawnBurst(hx, hy + 0.4f, hz, 14, 1f, 0.35f, 0.06f);
        gs.blasts.add(new float[]{hx, hy + 0.2f, hz, radius * 0.6f, 0f});
        float dist = (float) Math.hypot(gs.posX - hx, gs.posZ - hz);
        gs.screenShake = Math.min(0.9f, gs.screenShake + Math.max(0f, 0.7f - dist / 90f));
        if (gs.sound != null) gs.sound.playExplosion(dist * 1.5f);
    }

    // ------------------------------------------------------------------ damage API
    /** Ray vs the levitating capsule. Returns the monster hit (t written to outT[0]) or null. */
    public Mon rayHit(float ox, float oy, float oz, float dx, float dy, float dz, float maxT, float[] outT) {
        Mon best = null;
        float bestT = maxT;
        for (int i = 0; i < mons.size(); i++) {
            Mon m = mons.get(i);
            if (m.state == DYING) continue;
            float cx = m.x - ox, cz = m.z - oz;
            float a = dx * dx + dz * dz;
            if (a < 1e-6f) continue;
            float b = cx * dx + cz * dz;
            float t = b / a;
            if (t < 0.3f || t > bestT) continue;
            float px = ox + dx * t - m.x, pz = oz + dz * t - m.z;
            if (px * px + pz * pz > RADIUS * RADIUS) continue;
            float hy = oy + dy * t;
            if (hy < m.y + 0.2f || hy > m.y + HEIGHT) continue;
            bestT = t; best = m;
            if (outT != null) { outT[0] = t; outT[1] = hy > m.y + HEIGHT - 1.1f ? 1f : 0f; }
        }
        return best;
    }

    public void damage(Mon m, float dmg, boolean byPlayer) {
        if (m.state == DYING) return;
        m.hp -= dmg;
        m.hurt = 0.12f;
        if (byPlayer && gs.dmgPopups.size() < 24)
            gs.dmgPopups.add(new float[]{m.x, m.y + HEIGHT + 0.3f, m.z, Math.round(dmg), 0.9f, 0f});
        if (m.hp <= 0f) die(m, byPlayer);
        else if (byPlayer && m.state == ROAM) { m.state = HUNT; m.stateT = 0f; }
    }

    private void die(Mon m, boolean byPlayer) {
        m.state = DYING;
        m.deathT = 0f;
        m.hp = 0f;
        gs.spawnExplosionFx(m.x, m.y + 2f, m.z, 6f);
        if (gs.sound != null) gs.sound.playRoar((float) Math.hypot(gs.posX - m.x, gs.posZ - m.z));
        // loot shower
        int[] loot = {Level.PK_COIN, Level.PK_COIN, Level.PK_COIN, Level.PK_AWM, Level.PK_VEST, Level.PK_HELMET, Level.PK_MEDKIT, Level.PK_FRAG, Level.PK_GLOO};
        float gy = gs.groundY(m.x, m.z);
        for (int i = 0; i < loot.length; i++) {
            float a = i * 0.698f;
            GameState.Pickup p = new GameState.Pickup();
            p.type = loot[i];
            p.x = m.x + (float) Math.sin(a) * 2.2f;
            p.z = m.z + (float) Math.cos(a) * 2.2f;
            p.y = gs.computeSupportY(p.x, gy + 2f, p.z, false);
            p.premium = true;
            p.value = 250;
            p.respawnTimer = 1e9f;
            gs.pickups.add(p);
        }
        if (byPlayer) {
            killedByPlayer++;
            gs.addCoins(500, "RAKSHAS SLAIN");
            gs.showBanner("\u2694 " + NAMES[m.id % 2] + " SLAIN!  +500 COINS");
            gs.score += 1500;
        }
        if (gs.br != null) gs.br.addFeed(NAMES[m.id % 2] + " has fallen", byPlayer);
    }

    public void blast(float x, float y, float z, float radius, float maxDmg, boolean byPlayer) {
        for (int i = 0; i < mons.size(); i++) {
            Mon m = mons.get(i);
            float dx = m.x - x, dy = m.y + 2f - y, dz = m.z - z;
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < radius + RADIUS) damage(m, maxDmg * 1.6f * (1f - d / (radius + RADIUS) * 0.7f), byPlayer);
        }
    }

    public void vehicleHit(GameState.Vehicle v, float hit, float dt) {
        for (int i = 0; i < mons.size(); i++) {
            Mon m = mons.get(i);
            if (m.state == DYING || m.y - v.y > 3f) continue;
            float dx = m.x - v.x, dz = m.z - v.z;
            if (dx * dx + dz * dz < (hit + RADIUS) * (hit + RADIUS)) {
                damage(m, Math.abs(v.speed) * 9f * dt * 10f, true);
                v.speed *= -0.3f;
                v.hp -= 90f;
                gs.screenShake = 0.6f;
            }
        }
    }

    public Mon nearest(float x, float z) {
        Mon best = null; float bd = 1e18f;
        for (int i = 0; i < mons.size(); i++) {
            Mon m = mons.get(i);
            if (m.state == DYING) continue;
            float d = (m.x - x) * (m.x - x) + (m.z - z) * (m.z - z);
            if (d < bd) { bd = d; best = m; }
        }
        return best;
    }

    private float clampW(float v) { return Math.max(20f, Math.min(gs.map.worldSize - 20f, v)); }

    private static float wrap(float a) {
        while (a > Math.PI) a -= 6.2831853f;
        while (a < -Math.PI) a += 6.2831853f;
        return a;
    }
}
