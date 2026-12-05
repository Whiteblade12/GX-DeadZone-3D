package com.godex.gxfps;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * GX Dead Zone v5.0 - Battlegrounds 3D (Free Fire Open-World Simulation & Combat Engine).
 * Thread-safe (synchronized on GameState instance between GL thread and UI touch thread).
 */
public class GameState {

    public static final int SCREEN_LOBBY = 0;
    public static final int SCREEN_PLAYING = 1;
    public static final int SCREEN_PAUSED = 2;
    public static final int SCREEN_HOWTO = 3;
    public static final int SCREEN_GAMEOVER = 4;
    public static final int SCREEN_VICTORY = 5; // BOOYAH!

    // 5 Iconic Free Fire Weapons
    public static final int W_USP = 0;
    public static final int W_SHOTGUN = 1;
    public static final int W_MP40 = 2;
    public static final int W_SCAR = 3;
    public static final int W_AWM = 4;

    public static final String[] WEAPON_NAMES = {
        "G18 PISTOL", "M1887", "MP40 SMG", "SCAR RIFLE", "AWM SNIPER"
    };
    public static final int[] MAG_SIZE     = {15,  4,  28,  30,   5};
    public static final float[] FIRE_CD    = {0.20f, 0.62f, 0.088f, 0.115f, 0.92f};
    public static final int[] BASE_DMG     = {24, 19,  18,  27, 135};
    public static final float[] SPREAD_HIP = {0.022f, 0.085f, 0.042f, 0.032f, 0.055f};
    public static final float[] SPREAD_ADS = {0.006f, 0.048f, 0.014f, 0.007f, 0.001f};
    public static final float[] RELOAD_DUR = {0.85f, 1.25f, 1.05f, 1.15f, 1.45f};
    public static final float[] SCOPE_FOV  = {50f,   52f,   46f,   36f,   17f}; // 17 deg = 4x Sniper!

    public static class Enemy {
        public int type;              // 0=Rusher(MP40), 1=Striker(SCAR), 2=Breacher(M1887), 3=Elite(SCAR/AWM)
        public int weaponType;        // 1..4 real 3D firearm held in both hands!
        public float x, y, z;
        public float visualY;         // smoothed elevation for silky stair climbing!
        public float vx, vz;          // smoothed world velocity (zero robotic jitter!)
        public float yaw, aimPitch;   // smoothed body yaw & vertical aim pitch
        public float speedBlend;      // 0=idle .. 1=full sprint (smooth gait blend)
        public float crouchBlend;     // 0=standing .. 1=tactical crouch
        public boolean wantCrouch;
        public float crouchTimer;

        public float hp, maxHp;
        public float baseSpeed;
        public float animPhase;
        public float attackCd;
        public float strafeSign;
        public float strafeTimer;
        public float hurtFlash;
        public float muzzleFlash;
        public float recoilKick;
        public boolean alive = true;
        public float deathAnim;       // 0 -> 1 smooth fall
        public float deathTimer;
    }

    public static class Vehicle {
        public int type;              // 0 = Tactical 4x4 Jeep, 1 = Monster Sports Pickup
        public float x, y, z;
        public float yaw;
        public float speed;           // m/s signed
        public float steer;           // -1 .. +1
        public float wheelSpin;       // radians
        public float hp = 400f, maxHp = 400f;
    }

    public static class GlooWall {
        public float x, y, z;
        public float yaw;             // faces back toward player / blocks along normal
        public float hp = 240f, maxHp = 240f;
        public float life = 30f;      // seconds before melting
        public float hitFlash;
        public float deployScale;     // 0 -> 1 quick pop-up animation!
    }

    public static class Pickup {
        public int type;              // Level.PK_*
        public float x, y, z;
        public boolean active = true;
        public float respawnTimer;
        public float spin;
    }

    public static class Tracer {
        public float x0, y0, z0, x1, y1, z1;
        public float life, maxLife;
        public float r, g, b;
    }

    public static class Particle {
        public float x, y, z;
        public float vx, vy, vz;
        public float life, maxLife, size;
        public float r, g, b;
    }

    // ---- App & Mode State ----
    public int screen = SCREEN_LOBBY;
    public int gameMode = Level.MODE_CLASSIC_BR; // 0=Classic BR, 1=Clash TDM, 2=Survival
    public Level.MapDef map;
    public volatile boolean mapDirty = true;     // signals GL renderer to rebuild WorldMeshes

    // ---- Player Transform, Stance & Camera ----
    public float posX = 35.5f, posY = 0f, posZ = 39.5f;
    public float velX = 0f, velY = 0f, velZ = 0f;
    public boolean onGround = true;
    public float coyoteTimer = 0f;

    public float yaw = 3.14f;
    public float pitch = -0.04f;
    public boolean thirdPerson = true;           // Free Fire TPP default!
    public float tppBlend = 1f;                  // 1 = TPP, 0 = FPP
    public boolean crouching = false;
    public float crouchBlend = 0f;               // 0..1 smooth crouch
    public boolean sprintLocked = false;         // Free Fire Auto-Sprint button!
    public boolean isSprinting = false;
    public boolean scoped = false;               // ADS / Scope toggle!
    public float scopeBlend = 0f;                // 0..1 smooth FOV & stance zoom

    public float playerSpeedBlend = 0f;          // 0..1 smooth player walk/run anim
    public float playerAnimPhase = 0f;
    public float playerLean = 0f;

    // ---- Player Health, Armor, Inventory & Weapons ----
    public int hp = 100, maxHp = 100;
    public int vestLevel = 0;                    // 0..3
    public float vestHp = 0f;
    public int helmetLevel = 0;                  // 0..3
    public float helmetHp = 0f;
    public int glooCount = 3;
    public int medkitCount = 2;
    public float healCd = 0f;

    public final boolean[] owned = new boolean[5];
    public final int[] magAmmo = new int[5];
    public final int[] reserveAmmo = new int[5];
    public int currentWeapon = W_MP40;
    public float fireTimer = 0f;
    public float reloadTimer = 0f;
    public boolean reloading = false;
    public float weaponRecoil = 0f;
    public float muzzleTimer = 0f;
    public float walkBobPhase = 0f;
    public float walkBobAmp = 0f;

    // ---- Driving State ----
    public Vehicle drivingVehicle = null;
    public Vehicle nearbyVehicle = null;

    // ---- Match / BR Safe Zone / TDM / Wave State ----
    public int score = 0;
    public int highScore = 0;
    public int kills = 0;
    public int headshots = 0;
    public int wave = 1;
    public int brAlive = 30;                     // Classic BR survivors remaining!
    public int brSimDeathsLeft = 14;             // background off-screen BR skirmishes
    public float brSkirmishTimer = 5.5f;
    public float zoneCenterX = 36f, zoneCenterZ = 36f;
    public float zoneRadius = 48f, zoneTargetRadius = 14f;
    public float zoneTickTimer = 0f;
    public boolean outsideZone = false;

    public int tdmTargetKills = 20;
    public int tdmEnemyScore = 0;

    public int toSpawnInWave = 0;
    public float spawnCooldown = 0f;
    public float waveBannerTimer = 0f;

    // ---- Input Controls ----
    public float moveJoyX = 0f, moveJoyY = 0f;
    public boolean fireHeld = false;

    // ---- HUD Feedback ----
    public float hitMarkerTimer = 0f;
    // v5.0 floating damage numbers {x, y, z, dmg, life, headshot(0/1)} + kill-streak banners
    public final java.util.ArrayList<float[]> dmgPopups = new java.util.ArrayList<float[]>();
    public final float[] lastViewProj = new float[16];
    public boolean viewProjValid = false;
    public int killStreak = 0;
    public float killStreakTimer = 0f;
    public String streakText = "";
    public float streakBannerTimer = 0f;
    public boolean lastHitHeadshot = false;
    public float hurtFlashTimer = 0f;
    public float pickupFlashTimer = 0f;
    public float screenShake = 0f;
    public String bannerText = "";
    public float bannerTimer = 0f;
    public String killFeedText = "";
    public float killFeedTimer = 0f;
    public float clock = 0f;

    public final List<Enemy> enemies = new ArrayList<Enemy>();
    public final List<Vehicle> vehicles = new ArrayList<Vehicle>();
    public final List<GlooWall> glooWalls = new ArrayList<GlooWall>();
    public final List<Pickup> pickups = new ArrayList<Pickup>();
    public final List<Tracer> tracers = new ArrayList<Tracer>();
    public final List<Particle> particles = new ArrayList<Particle>();

    private final Random rng = new Random();
    private final SharedPreferences prefs;
    public final SoundEngine sound;

    public GameState(Context ctx, SoundEngine sound) {
        this.sound = sound;
        this.prefs = ctx.getSharedPreferences("gx_deadzone_ff_v4", Context.MODE_PRIVATE);
        this.highScore = prefs.getInt("high_score", 0);
        this.map = Level.buildMap(gameMode);
    }

    public synchronized void selectMode(int mode) {
        if (mode < 0 || mode > 2) mode = 0;
        this.gameMode = mode;
        this.map = Level.buildMap(mode);
        this.mapDirty = true;
    }

    public synchronized void startNewGame() {
        map = Level.buildMap(gameMode);
        mapDirty = true;

        posX = map.playerX;
        posY = map.playerY;
        posZ = map.playerZ;
        velX = velY = velZ = 0f;
        onGround = true;
        yaw = map.playerYaw;
        pitch = -0.03f;

        crouching = false;
        crouchBlend = 0f;
        sprintLocked = false;
        isSprinting = false;
        scoped = false;
        scopeBlend = 0f;
        drivingVehicle = null;
        nearbyVehicle = null;

        hp = 100;
        maxHp = 100;
        score = 0;
        kills = 0;
        headshots = 0;
        tdmEnemyScore = 0;

        for (int i = 0; i < 5; i++) {
            owned[i] = false;
            magAmmo[i] = 0;
            reserveAmmo[i] = 0;
        }
        owned[W_USP] = true;
        magAmmo[W_USP] = MAG_SIZE[W_USP];
        reserveAmmo[W_USP] = 999;

        if (gameMode == Level.MODE_CLASH_TDM) {
            // Clash TDM starts with full competitive loadout + Lv.2 Armor + 3 Gloo Walls!
            owned[W_MP40] = true;    magAmmo[W_MP40] = MAG_SIZE[W_MP40];       reserveAmmo[W_MP40] = 140;
            owned[W_SCAR] = true;    magAmmo[W_SCAR] = MAG_SIZE[W_SCAR];       reserveAmmo[W_SCAR] = 150;
            owned[W_SHOTGUN] = true; magAmmo[W_SHOTGUN] = MAG_SIZE[W_SHOTGUN]; reserveAmmo[W_SHOTGUN] = 24;
            currentWeapon = W_SCAR;
            vestLevel = 2;   vestHp = 100f;
            helmetLevel = 2; helmetHp = 100f;
            glooCount = 3;
            medkitCount = 2;
        } else {
            // Classic BR & Survival start with G18 + MP40 + Lv.1 Vest + 3 Gloo Walls + 2 Medkits!
            owned[W_MP40] = true;
            magAmmo[W_MP40] = MAG_SIZE[W_MP40];
            reserveAmmo[W_MP40] = 90;
            currentWeapon = W_MP40;
            vestLevel = 1;   vestHp = 100f;
            helmetLevel = 1; helmetHp = 100f;
            glooCount = 3;
            medkitCount = 2;
        }

        reloading = false;
        reloadTimer = 0f;
        fireTimer = 0f;
        weaponRecoil = 0f;
        muzzleTimer = 0f;
        hitMarkerTimer = 0f;
        hurtFlashTimer = 0f;
        pickupFlashTimer = 0f;
        screenShake = 0f;
        moveJoyX = 0f;
        moveJoyY = 0f;
        fireHeld = false;

        enemies.clear();
        vehicles.clear();
        glooWalls.clear();
        pickups.clear();
        tracers.clear();
        particles.clear();

        for (int i = 0; i < map.vehicles.size(); i++) {
            float[] vd = map.vehicles.get(i);
            Vehicle v = new Vehicle();
            v.type = (int) vd[0];
            v.x = vd[1]; v.y = 0f; v.z = vd[2]; v.yaw = vd[3];
            vehicles.add(v);
        }

        for (int i = 0; i < map.pickups.size(); i++) {
            float[] pk = map.pickups.get(i);
            Pickup p = new Pickup();
            p.type = (int) pk[0];
            p.x = pk[1]; p.y = pk[2]; p.z = pk[3];
            p.spin = i * 0.9f;
            pickups.add(p);
        }

        if (gameMode == Level.MODE_CLASSIC_BR) {
            zoneCenterX = map.worldSize * 0.5f + (rng.nextFloat() - 0.5f) * 8f;
            zoneCenterZ = map.worldSize * 0.5f + (rng.nextFloat() - 0.5f) * 8f;
            zoneRadius = map.worldSize * 0.72f;
            zoneTargetRadius = 12.5f;
            brAlive = 25;         // You + 24 other Battle Royale fighters!
            brSimDeathsLeft = 10; // simulated distant skirmishes while 14 real 3D fighters spawn!
            toSpawnInWave = 14;
            spawnCooldown = 0.2f;
            showBanner("CLASSIC BATTLE ROYALE  \u2022  SURVIVE TO #1!");
        } else if (gameMode == Level.MODE_CLASH_TDM) {
            toSpawnInWave = 5;
            spawnCooldown = 0.2f;
            showBanner("CLASH TDM  \u2022  FIRST TO " + tdmTargetKills + " KILLS!");
        } else {
            wave = 1;
            beginSurvivalWave(1);
        }

        screen = SCREEN_PLAYING;
    }

    private void beginSurvivalWave(int w) {
        wave = w;
        toSpawnInWave = 5 + w * 2;
        spawnCooldown = 0.5f;
        waveBannerTimer = 2.5f;
        showBanner("SURVIVAL WAVE " + w + "  \u2022  INCOMING SQUADS!");
    }

    private void showBanner(String txt) {
        bannerText = txt;
        bannerTimer = 2.6f;
    }

    private void showKillFeed(String txt) {
        killFeedText = txt;
        killFeedTimer = 2.4f;
    }

    // ================================================================ PLAYER ACTIONS
    public synchronized void toggleCameraMode() {
        thirdPerson = !thirdPerson;
        showBanner(thirdPerson ? "3RD-PERSON VIEW (TPP)" : "1ST-PERSON VIEW (FPP)");
    }

    public synchronized void jump() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null) return;
        if (onGround || coyoteTimer > 0f) {
            velY = 5.95f;
            onGround = false;
            coyoteTimer = 0f;
            crouching = false;
            sound.playJump();
        }
    }

    public synchronized void toggleCrouch() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null) return;
        crouching = !crouching;
        if (crouching) sprintLocked = false;
    }

    public synchronized void toggleSprintLock() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null) return;
        sprintLocked = !sprintLocked;
        if (sprintLocked) {
            crouching = false;
            scoped = false;
        }
    }

    public synchronized void toggleScope() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null) return;
        scoped = !scoped;
        if (scoped) sprintLocked = false;
    }

    public synchronized void selectWeapon(int slot) {
        if (slot >= 0 && slot < 5 && owned[slot] && slot != currentWeapon) {
            currentWeapon = slot;
            reloading = false;
            reloadTimer = 0f;
            scoped = false;
            weaponRecoil = 0.12f;
        }
    }

    public synchronized void cycleNextWeapon() {
        for (int k = 1; k <= 5; k++) {
            int nxt = (currentWeapon + k) % 5;
            if (owned[nxt]) {
                selectWeapon(nxt);
                return;
            }
        }
    }

    public synchronized void reload() {
        if (screen != SCREEN_PLAYING || reloading || drivingVehicle != null) return;
        int w = currentWeapon;
        if (magAmmo[w] >= MAG_SIZE[w]) return;
        if (w != W_USP && reserveAmmo[w] <= 0) {
            showBanner("NO RESERVE AMMO!");
            return;
        }
        reloading = true;
        reloadTimer = RELOAD_DUR[w];
        scoped = false;
        sound.playReload();
    }

    public synchronized void useMedkit() {
        if (screen != SCREEN_PLAYING || medkitCount <= 0 || hp >= maxHp || healCd > 0f) return;
        medkitCount--;
        hp = Math.min(maxHp, hp + 55);
        healCd = 1.2f;
        pickupFlashTimer = 0.35f;
        sound.playPickup();
        showBanner("MEDKIT USED  +55 HP!");
    }

    /** Instant Free Fire Gloo Wall Shield deployment right in front of player aim! */
    public synchronized void deployGlooWall() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null) return;
        if (glooCount <= 0) {
            showBanner("NO GLOO WALLS LEFT!");
            return;
        }
        glooCount--;
        float fx = (float) Math.sin(yaw), fz = (float) Math.cos(yaw);
        float gx = posX + fx * 2.55f;
        float gz = posZ + fz * 2.55f;
        gx = clamp(gx, 1.5f, map.worldSize - 1.5f);
        gz = clamp(gz, 1.5f, map.worldSize - 1.5f);
        float gy = computeSupportY(gx, posY + 0.5f, gz, false);

        GlooWall gw = new GlooWall();
        gw.x = gx;
        gw.y = gy;
        gw.z = gz;
        gw.yaw = yaw + (float) Math.PI; // convex crystal front faces outward!
        gw.deployScale = 0.2f;
        glooWalls.add(gw);

        if (glooWalls.size() > 8) glooWalls.remove(0);
        sound.playGloo();
        spawnBurst(gx, gy + 0.9f, gz, 14, 0.25f, 0.92f, 1.0f);
    }

    /** Enter or Exit a nearby 3D Jeep / Monster Pickup Truck! */
    public synchronized void toggleDrive() {
        if (screen != SCREEN_PLAYING) return;
        if (drivingVehicle != null) {
            // Hop out cleanly beside the driver's door!
            Vehicle v = drivingVehicle;
            float rx = (float) Math.cos(v.yaw), rz = -(float) Math.sin(v.yaw);
            posX = clamp(v.x - rx * 1.75f, 1.2f, map.worldSize - 1.2f);
            posZ = clamp(v.z - rz * 1.75f, 1.2f, map.worldSize - 1.2f);
            posY = computeSupportY(posX, v.y + 0.6f, posZ, true);
            velX = velY = velZ = 0f;
            drivingVehicle = null;
            sound.playPickup();
            showBanner("EXITED VEHICLE");
        } else if (nearbyVehicle != null) {
            drivingVehicle = nearbyVehicle;
            crouching = false;
            scoped = false;
            sprintLocked = false;
            reloading = false;
            sound.playPickup();
            showBanner(drivingVehicle.type == 0 ? "DRIVING 4x4 TACTICAL JEEP!" : "DRIVING MONSTER PICKUP!");
        }
    }

    /** Look rotation + Free Fire "Drag-Up Headshot" support when dragging Fire button! */
    public synchronized void addLookDelta(float dx, float dy, boolean fromFireButton) {
        if (screen != SCREEN_PLAYING) return;
        float sens = scoped ? 0.0024f : 0.0046f;
        yaw -= dx * sens;
        float pitchScale = (fromFireButton && dy < 0f) ? 1.28f : 1.0f; // crisp upward drag-headshot feel!
        pitch = clamp(pitch - dy * sens * pitchScale, -1.18f, 1.12f);

        // Subtle Free Fire magnetic aim-assist when dragging while firing!
        if (fromFireButton && fireHeld) {
            applySoftAimAssist();
        }
    }

    private void applySoftAimAssist() {
        float fx = (float) (Math.cos(pitch) * Math.sin(yaw));
        float fy = (float) Math.sin(pitch);
        float fz = (float) (Math.cos(pitch) * Math.cos(yaw));
        float eyeY = getPlayerEyeY();
        Enemy best = null;
        float bestDot = 0.965f;
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            if (!e.alive) continue;
            float dx = e.x - posX;
            float dy = (e.visualY + 1.38f - e.crouchBlend * 0.42f) - eyeY;
            float dz = e.z - posZ;
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < 1.5f || d > 42f) continue;
            float dot = (dx * fx + dy * fy + dz * fz) / d;
            if (dot > bestDot && hasLineOfSight3D(posX, eyeY, posZ, e.x, e.visualY + 1.3f, e.z)) {
                bestDot = dot;
                best = e;
            }
        }
        if (best != null) {
            float tx = best.x - posX, tz = best.z - posZ;
            float targetYaw = (float) Math.atan2(tx, tz);
            float dYaw = wrapAngle(targetYaw - yaw);
            yaw += dYaw * 0.14f;
        }
    }

    // ================================================================ MAIN UPDATE TICK
    public synchronized void update(float dt) {
        if (dt > 0.05f) dt = 0.05f;
        clock += dt;

        if (screen != SCREEN_PLAYING) return;

        // Decay timers & smooth blends
        if (fireTimer > 0f) fireTimer -= dt;
        if (muzzleTimer > 0f) muzzleTimer -= dt;
        if (hitMarkerTimer > 0f) hitMarkerTimer -= dt;
        if (killStreakTimer > 0f) killStreakTimer -= dt;
        if (streakBannerTimer > 0f) streakBannerTimer -= dt;
        for (int pi = dmgPopups.size() - 1; pi >= 0; pi--) {
            float[] dp = dmgPopups.get(pi);
            dp[4] -= dt;
            dp[1] += dt * 0.9f;
            if (dp[4] <= 0f) dmgPopups.remove(pi);
        }
        if (hurtFlashTimer > 0f) hurtFlashTimer -= dt;
        if (pickupFlashTimer > 0f) pickupFlashTimer -= dt;
        if (waveBannerTimer > 0f) waveBannerTimer -= dt;
        if (bannerTimer > 0f) bannerTimer -= dt;
        if (killFeedTimer > 0f) killFeedTimer -= dt;
        if (healCd > 0f) healCd -= dt;
        if (screenShake > 0f) screenShake = Math.max(0f, screenShake - dt * 3.2f);
        if (weaponRecoil > 0f) weaponRecoil = Math.max(0f, weaponRecoil - dt * 5.2f);

        // Reload completion
        if (reloading) {
            reloadTimer -= dt;
            if (reloadTimer <= 0f) {
                reloading = false;
                int w = currentWeapon;
                int need = MAG_SIZE[w] - magAmmo[w];
                if (w == W_USP) {
                    magAmmo[w] = MAG_SIZE[w];
                } else {
                    int take = Math.min(need, reserveAmmo[w]);
                    magAmmo[w] += take;
                    reserveAmmo[w] -= take;
                }
            }
        }

        // Smooth camera & stance blends
        float tppTarget = (thirdPerson || drivingVehicle != null) ? 1f : 0f;
        tppBlend += (tppTarget - tppBlend) * Math.min(1f, dt * 11f);
        float crTarget = (crouching && drivingVehicle == null) ? 1f : 0f;
        crouchBlend += (crTarget - crouchBlend) * Math.min(1f, dt * 12f);
        float scTarget = (scoped && !reloading && drivingVehicle == null) ? 1f : 0f;
        scopeBlend += (scTarget - scopeBlend) * Math.min(1f, dt * 13f);

        // Update player OR driving vehicle!
        if (drivingVehicle != null) {
            updateDrivingVehicle(dt);
        } else {
            updatePlayerOnFoot(dt);
            if (fireHeld) tryFirePlayerWeapon();
        }

        // Check nearest vehicle for contextual DRIVE button
        nearbyVehicle = null;
        if (drivingVehicle == null) {
            float bestD2 = 3.3f * 3.3f;
            for (int i = 0; i < vehicles.size(); i++) {
                Vehicle v = vehicles.get(i);
                float dx = v.x - posX, dz = v.z - posZ;
                float d2 = dx * dx + dz * dz;
                if (d2 < bestD2 && Math.abs(posY - v.y) < 1.6f) {
                    bestD2 = d2;
                    nearbyVehicle = v;
                }
            }
        }

        updateGlooWalls(dt);
        updatePickups(dt);
        updateModeAndSpawning(dt);
        updateEnemies(dt);
        updateTracersAndParticles(dt);
    }

    public float getPlayerEyeY() {
        return posY + 1.56f - crouchBlend * 0.48f;
    }

    private void updatePlayerOnFoot(float dt) {
        float jx = moveJoyX;
        float jy = moveJoyY;
        if (sprintLocked && Math.abs(jy) < 0.25f && Math.abs(jx) < 0.25f) {
            jy = 1.0f; // Free Fire hands-free Auto-Sprint forward!
        }

        float mag = (float) Math.sqrt(jx * jx + jy * jy);
        isSprinting = (!crouching && !scoped && !fireHeld) && (sprintLocked || (jy > 0.65f && mag > 0.82f));

        float topSpeed = crouching ? 2.75f : (scoped ? 2.65f : (isSprinting ? 6.35f : 4.45f));
        float fx = (float) Math.sin(yaw), fz = (float) Math.cos(yaw);
        float rx = (float) Math.cos(yaw), rz = -(float) Math.sin(yaw);

        float wishVx = 0f, wishVz = 0f;
        if (mag > 0.04f) {
            float scale = Math.min(1f, mag) / mag;
            wishVx = (fx * jy + rx * jx) * scale * topSpeed;
            wishVz = (fz * jy + rz * jx) * scale * topSpeed;
        }

        // Smooth acceleration & ground grip (feels ultra-fluid like Free Fire!)
        float accel = onGround ? 14.5f : 6.0f;
        velX += (wishVx - velX) * Math.min(1f, dt * accel);
        velZ += (wishVz - velZ) * Math.min(1f, dt * accel);

        float horizSpeed = (float) Math.sqrt(velX * velX + velZ * velZ);
        float targetSpeedBlend = clamp(horizSpeed / 6.0f, 0f, 1.15f);
        playerSpeedBlend += (targetSpeedBlend - playerSpeedBlend) * Math.min(1f, dt * 10f);
        playerLean += (clamp(-jx * 0.10f, -0.12f, 0.12f) - playerLean) * Math.min(1f, dt * 8f);
        if (horizSpeed > 0.15f && onGround) {
            playerAnimPhase += dt * (4.8f + horizSpeed * 1.45f);
            walkBobPhase += dt * (5.5f + horizSpeed * 1.1f);
            walkBobAmp = Math.min(1f, walkBobAmp + dt * 6f);
        } else {
            walkBobAmp = Math.max(0f, walkBobAmp - dt * 7f);
        }

        // Horizontal slide-collision against 3D walls, props, vehicles & Gloo Walls
        float radius = 0.34f;
        float charH = crouching ? 1.12f : 1.68f;
        float nx = posX + velX * dt;
        if (!collides3D(nx, posY, posZ, radius, charH, null)) {
            posX = nx;
        } else {
            velX = 0f;
        }
        float nz = posZ + velZ * dt;
        if (!collides3D(posX, posY, nz, radius, charH, null)) {
            posZ = nz;
        } else {
            velZ = 0f;
        }

        // Vertical Gravity + Smooth Stair / 2nd-Floor / Rooftop / Gloo-Wall Support!
        velY -= 15.8f * dt;
        float nextY = posY + velY * dt;

        // Check head bump against underside of 2nd-floor slabs!
        if (velY > 0f && hitsCeilingSlab(posX, nextY + charH, posZ)) {
            velY = 0f;
            nextY = posY;
        }

        float supportY = computeSupportY(posX, posY, posZ, true);
        if (nextY <= supportY + 0.04f && velY <= 0.6f) {
            // Step smoothly up stairs/curbs if support rose by <= 0.62m!
            if (supportY - posY <= 0.68f) {
                posY = supportY;
                velY = 0f;
                onGround = true;
                coyoteTimer = 0.12f;
            } else {
                posY = nextY;
                onGround = false;
            }
        } else {
            posY = Math.max(0f, nextY);
            onGround = (posY <= 0.001f && supportY <= 0.001f);
            if (onGround) { velY = 0f; coyoteTimer = 0.12f; }
            else if (coyoteTimer > 0f) coyoteTimer -= dt;
        }
    }

    private void updateDrivingVehicle(float dt) {
        Vehicle v = drivingVehicle;
        float throttle = moveJoyY;
        float steerIn = moveJoyX;

        v.steer += (steerIn - v.steer) * Math.min(1f, dt * 8f);
        float maxFwd = (v.type == 1) ? 14.5f : 13.2f; // ~52 KM/H!
        if (Math.abs(throttle) > 0.08f) {
            float targetSpd = throttle > 0 ? throttle * maxFwd : throttle * 6.5f;
            v.speed += (targetSpd - v.speed) * Math.min(1f, dt * 3.8f);
        } else {
            v.speed *= (float) Math.exp(-2.8f * dt);
            if (Math.abs(v.speed) < 0.05f) v.speed = 0f;
        }

        if (Math.abs(v.speed) > 0.25f) {
            float turnSign = v.speed >= 0f ? 1f : -1f;
            v.yaw -= v.steer * turnSign * dt * (1.85f * Math.min(1f, Math.abs(v.speed) / 4.5f));
        }
        v.wheelSpin += v.speed * dt * 2.4f;

        float fx = (float) Math.sin(v.yaw), fz = (float) Math.cos(v.yaw);
        float nx = v.x + fx * v.speed * dt;
        float nz = v.z + fz * v.speed * dt;
        float vRad = 1.15f;
        if (!collidesVehicle(nx, v.z, vRad)) {
            v.x = nx;
        } else {
            v.speed *= -0.25f;
        }
        if (!collidesVehicle(v.x, nz, vRad)) {
            v.z = nz;
        } else {
            v.speed *= -0.25f;
        }
        v.y = 0f;

        // Keep player seated in driver seat & gently align camera behind vehicle!
        posX = v.x;
        posY = v.y + 0.45f;
        posZ = v.z;
        if (Math.abs(v.speed) > 1.2f) {
            float dYaw = wrapAngle(v.yaw - yaw);
            yaw += dYaw * Math.min(1f, dt * 3.2f);
        }

        // High-speed Vehicle Roadkill Impact against enemies!
        if (Math.abs(v.speed) > 4.2f) {
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                if (!e.alive || e.y > 1.0f) continue;
                float dx = e.x - v.x, dz = e.z - v.z;
                if (dx * dx + dz * dz < 2.1f * 2.1f) {
                    damageEnemy(e, 160f, false, "ROADKILL");
                    screenShake = 0.45f;
                    sound.playHit();
                }
            }
        }
    }

    // ================================================================ 3D COLLISION & MULTI-FLOOR SUPPORT
    public float computeSupportY(float x, float curY, float z, boolean allowGlooTop) {
        float bestY = 0f;
        // 1. Climbable 3D Staircases!
        for (int i = 0; i < map.stairs.size(); i++) {
            Level.StairRamp st = map.stairs.get(i);
            if (x >= st.x0 - 0.15f && x <= st.x1 + 0.15f && z >= st.z0 - 0.20f && z <= st.z1 + 0.20f) {
                float ry = st.heightAt(x, z);
                if (curY >= ry - 0.85f && ry > bestY) {
                    bestY = ry;
                }
            }
        }
        // 2. 2nd-Floor Decks, Balconies & Walkable Rooftops!
        for (int i = 0; i < map.slabs.size(); i++) {
            Level.FloorSlab sl = map.slabs.get(i);
            if (x >= sl.x0 && x <= sl.x1 && z >= sl.z0 && z <= sl.z1) {
                if (curY >= sl.yTop - 0.62f && sl.yTop > bestY) {
                    bestY = sl.yTop;
                }
            }
        }
        // 3. Deployed Gloo Wall crystal crest (jump onto Gloo Wall -> roof trick!)
        if (allowGlooTop) {
            for (int i = 0; i < glooWalls.size(); i++) {
                GlooWall gw = glooWalls.get(i);
                if (pointInGlooFootprint(x, z, gw, 0.32f) && curY >= gw.y + 1.38f) {
                    bestY = Math.max(bestY, gw.y + 2.00f);
                }
            }
        }
        return bestY;
    }

    private boolean hitsCeilingSlab(float x, float headY, float z) {
        for (int i = 0; i < map.slabs.size(); i++) {
            Level.FloorSlab sl = map.slabs.get(i);
            if (x >= sl.x0 && x <= sl.x1 && z >= sl.z0 && z <= sl.z1) {
                float bot = sl.yTop - sl.thickness;
                if (headY > bot && headY < sl.yTop + 0.15f) return true;
            }
        }
        return false;
    }

    public boolean collides3D(float x, float y, float z, float r, float h, Enemy self) {
        float S = map.worldSize;
        if (x < 0.8f || z < 0.8f || x > S - 0.8f || z > S - 0.8f) return true;

        float yFoot = y + 0.42f; // allow stepping onto low sills/stairs <= 0.42m
        float yHead = y + h;

        // 1. Building WallBoxes (respects real doorways & upper/lower floors!)
        for (int i = 0; i < map.walls.size(); i++) {
            Level.WallBox wb = map.walls.get(i);
            if (yHead <= wb.y0 + 0.05f || yFoot >= wb.y1 - 0.05f) continue;
            if (x + r > wb.x0 && x - r < wb.x1 && z + r > wb.z0 && z - r < wb.z1) {
                return true;
            }
        }
        // 2. Outdoor Trees, Boulders, Crates & Barrels (on ground floor)
        if (y < 1.8f) {
            for (int i = 0; i < map.props.size(); i++) {
                Level.EnvProp pr = map.props.get(i);
                float dx = x - pr.x, dz = z - pr.z;
                float rr = r + pr.radius;
                if (dx * dx + dz * dz < rr * rr) return true;
            }
        }
        // 3. Parked Vehicles (solid cover!)
        if (y < 1.6f) {
            for (int i = 0; i < vehicles.size(); i++) {
                Vehicle v = vehicles.get(i);
                if (v == drivingVehicle) continue;
                float dx = x - v.x, dz = z - v.z;
                if (dx * dx + dz * dz < (r + 1.05f) * (r + 1.05f)) return true;
            }
        }
        // 4. Active Gloo Wall Shields (unless standing ON TOP of the Gloo Wall!)
        for (int i = 0; i < glooWalls.size(); i++) {
            GlooWall gw = glooWalls.get(i);
            if (y >= gw.y + 1.85f || yHead <= gw.y) continue;
            if (pointInGlooFootprint(x, z, gw, r)) return true;
        }
        // 5. Prevent enemy stacking
        if (self != null) {
            for (int i = 0; i < enemies.size(); i++) {
                Enemy o = enemies.get(i);
                if (o == self || !o.alive || Math.abs(o.y - y) > 1.2f) continue;
                float dx = x - o.x, dz = z - o.z;
                if (dx * dx + dz * dz < 0.62f * 0.62f) return true;
            }
        }
        return false;
    }

    private boolean collidesVehicle(float x, float z, float r) {
        float S = map.worldSize;
        if (x < 1.6f || z < 1.6f || x > S - 1.6f || z > S - 1.6f) return true;
        for (int i = 0; i < map.walls.size(); i++) {
            Level.WallBox wb = map.walls.get(i);
            if (wb.y1 < 0.3f || wb.y0 > 2.0f) continue;
            if (x + r > wb.x0 && x - r < wb.x1 && z + r > wb.z0 && z - r < wb.z1) return true;
        }
        for (int i = 0; i < map.props.size(); i++) {
            Level.EnvProp pr = map.props.get(i);
            float dx = x - pr.x, dz = z - pr.z;
            if (dx * dx + dz * dz < (r + pr.radius) * (r + pr.radius)) return true;
        }
        for (int i = 0; i < glooWalls.size(); i++) {
            if (pointInGlooFootprint(x, z, glooWalls.get(i), r)) return true;
        }
        return false;
    }

    private boolean pointInGlooFootprint(float x, float z, GlooWall gw, float pad) {
        float dx = x - gw.x, dz = z - gw.z;
        float c = (float) Math.cos(-gw.yaw), s = (float) Math.sin(-gw.yaw);
        float lx = dx * c - dz * s;
        float lz = dx * s + dz * c;
        return Math.abs(lx) < (1.28f + pad) && Math.abs(lz + 0.18f) < (0.28f + pad);
    }

    // ================================================================ 3D RAYCASTING & WEAPON COMBAT
    /** Returns distance along unit ray (ox,oy,oz)+t*(dx,dy,dz) to nearest solid world WallBox/Slab/GlooWall! */
    public float raycastWorld3D(float ox, float oy, float oz, float dx, float dy, float dz, float maxDist, GlooWall[] hitGlooOut) {
        float bestT = maxDist;

        for (int i = 0; i < map.walls.size(); i++) {
            Level.WallBox wb = map.walls.get(i);
            float t = rayAABB(ox, oy, oz, dx, dy, dz, wb.x0, wb.y0, wb.z0, wb.x1, wb.y1, wb.z1, bestT);
            if (t >= 0f && t < bestT) bestT = t;
        }
        for (int i = 0; i < map.slabs.size(); i++) {
            Level.FloorSlab sl = map.slabs.get(i);
            float t = rayAABB(ox, oy, oz, dx, dy, dz, sl.x0, sl.yTop - sl.thickness, sl.z0, sl.x1, sl.yTop, sl.z1, bestT);
            if (t >= 0f && t < bestT) bestT = t;
        }
        if (dy < -1e-4f) {
            float tg = -oy / dy;
            if (tg > 0f && tg < bestT) bestT = tg;
        }
        // Check Gloo Wall Shield ray block!
        for (int i = 0; i < glooWalls.size(); i++) {
            GlooWall gw = glooWalls.get(i);
            float tx = ox - gw.x, tz = oz - gw.z;
            float c = (float) Math.cos(-gw.yaw), s = (float) Math.sin(-gw.yaw);
            float lox = tx * c - tz * s, loz = tx * s + tz * c;
            float ldx = dx * c - dz * s, ldz = dx * s + dz * c;
            float t = rayAABB(lox, oy, loz, ldx, dy, ldz, -1.32f, gw.y, -0.45f, 1.32f, gw.y + 2.02f, 0.12f, bestT);
            if (t >= 0f && t < bestT) {
                bestT = t;
                if (hitGlooOut != null) hitGlooOut[0] = gw;
            }
        }
        return bestT;
    }

    private float rayAABB(float ox, float oy, float oz, float dx, float dy, float dz,
                          float x0, float y0, float z0, float x1, float y1, float z1, float maxT) {
        float tmin = 0f, tmax = maxT;
        if (Math.abs(dx) < 1e-6f) { if (ox < x0 || ox > x1) return -1f; }
        else {
            float inv = 1f / dx;
            float t1 = (x0 - ox) * inv, t2 = (x1 - ox) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmin > tmax) return -1f;
        }
        if (Math.abs(dy) < 1e-6f) { if (oy < y0 || oy > y1) return -1f; }
        else {
            float inv = 1f / dy;
            float t1 = (y0 - oy) * inv, t2 = (y1 - oy) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmin > tmax) return -1f;
        }
        if (Math.abs(dz) < 1e-6f) { if (oz < z0 || oz > z1) return -1f; }
        else {
            float inv = 1f / dz;
            float t1 = (z0 - oz) * inv, t2 = (z1 - oz) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmin > tmax) return -1f;
        }
        return tmin;
    }

    public boolean hasLineOfSight3D(float x0, float y0, float z0, float x1, float y1, float z1) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.05f) return true;
        float t = raycastWorld3D(x0, y0, z0, dx / dist, dy / dist, dz / dist, dist, null);
        return t >= dist - 0.12f;
    }

    private void tryFirePlayerWeapon() {
        if (fireTimer > 0f || reloading) return;
        int w = currentWeapon;
        if (magAmmo[w] <= 0) {
            reload();
            return;
        }

        magAmmo[w]--;
        fireTimer = FIRE_CD[w];
        muzzleTimer = 0.065f;
        weaponRecoil = (w == W_AWM) ? 1.0f : (w == W_SHOTGUN ? 0.85f : 0.42f);
        screenShake = Math.min(0.45f, screenShake + (w == W_AWM ? 0.22f : (w == W_SHOTGUN ? 0.16f : 0.05f)));
        sound.playWeapon(w);

        int pellets = (w == W_SHOTGUN) ? 8 : 1;
        float spread = (scoped ? SPREAD_ADS[w] : SPREAD_HIP[w]) * (1f - crouchBlend * 0.32f);
        float baseDmg = BASE_DMG[w];

        boolean anyHit = false;
        boolean anyHead = false;
        float eyeY = getPlayerEyeY();
        float rx = (float) Math.cos(yaw), rz = -(float) Math.sin(yaw);

        for (int p = 0; p < pellets; p++) {
            float sy = yaw + (rng.nextFloat() - 0.5f) * 2f * spread;
            float sp = pitch + (rng.nextFloat() - 0.5f) * 2f * spread;
            float dx = (float) (Math.cos(sp) * Math.sin(sy));
            float dy = (float) Math.sin(sp);
            float dz = (float) (Math.cos(sp) * Math.cos(sy));

            GlooWall[] hitGloo = new GlooWall[1];
            float wallT = raycastWorld3D(posX, eyeY, posZ, dx, dy, dz, 78f, hitGloo);

            Enemy bestE = null;
            float bestT = wallT;
            boolean bestHead = false;

            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                if (!e.alive) continue;
                float ex = e.x - posX, ez = e.z - posZ;
                float tProj = ex * dx + (e.visualY + 0.9f - eyeY) * dy + ez * dz;
                if (tProj < 0.25f || tProj >= bestT) continue;

                float hx = posX + dx * tProj;
                float hy = eyeY + dy * tProj;
                float hz = posZ + dz * tProj;

                float bodyTop = e.visualY + 1.72f - e.crouchBlend * 0.42f;
                float headBot = bodyTop - 0.34f;
                if (hy >= e.visualY + 0.05f && hy <= bodyTop + 0.06f) {
                    float rad = (hy >= headBot) ? 0.24f : 0.36f;
                    float d2 = (hx - e.x) * (hx - e.x) + (hz - e.z) * (hz - e.z);
                    if (d2 <= rad * rad) {
                        bestT = tProj;
                        bestE = e;
                        bestHead = (hy >= headBot);
                    }
                }
            }

            float endX = posX + dx * bestT;
            float endY = eyeY + dy * bestT;
            float endZ = posZ + dz * bestT;

            Tracer tr = new Tracer();
            tr.x0 = posX + rx * 0.22f + dx * 0.45f;
            tr.y0 = eyeY - 0.14f + dy * 0.45f;
            tr.z0 = posZ + rz * 0.22f + dz * 0.45f;
            tr.x1 = endX; tr.y1 = endY; tr.z1 = endZ;
            tr.maxLife = (w == W_AWM) ? 0.14f : 0.065f;
            tr.life = tr.maxLife;
            tr.r = 1.0f; tr.g = (w == W_AWM) ? 0.95f : 0.86f; tr.b = 0.38f;
            tracers.add(tr);

            if (bestE != null) {
                anyHit = true;
                if (bestHead) anyHead = true;
                float dmg = bestHead ? baseDmg * 2.15f : baseDmg;
                damageEnemy(bestE, dmg, bestHead, WEAPON_NAMES[w]);
                spawnBurst(endX, endY, endZ, bestHead ? 10 : 5,
                        bestHead ? 1.0f : 0.95f, bestHead ? 0.25f : 0.18f, 0.16f);
            } else if (hitGloo[0] != null) {
                hitGloo[0].hp -= baseDmg;
                hitGloo[0].hitFlash = 0.14f;
                spawnBurst(endX, endY, endZ, 5, 0.30f, 0.94f, 1.0f);
            } else if (bestT < 77f) {
                spawnBurst(endX - dx * 0.06f, endY - dy * 0.06f, endZ - dz * 0.06f, 4, 1.0f, 0.85f, 0.45f);
            }
        }

        if (anyHit) {
            hitMarkerTimer = 0.18f;
            lastHitHeadshot = anyHead;
            if (anyHead) sound.playHeadshot(); else sound.playHit();
        }
        if (magAmmo[w] == 0) reload();
    }

    private void damageEnemy(Enemy e, float dmg, boolean headshot, String src) {
        if (!e.alive) return;
        e.hp -= dmg;
        e.hurtFlash = 0.15f;
        if (dmgPopups.size() < 24) {
            dmgPopups.add(new float[]{e.x + (float) (Math.random() - 0.5) * 0.4f,
                    e.visualY + (headshot ? 1.95f : 1.55f), e.z, Math.round(dmg), 0.9f, headshot ? 1f : 0f});
        }
        if (e.hp <= 0f) {
            e.alive = false;
            killStreak = (killStreakTimer > 0f) ? killStreak + 1 : 1;
            killStreakTimer = 7.0f;
            if (killStreak >= 2) {
                streakText = killStreak == 2 ? "DOUBLE KILL" : (killStreak == 3 ? "TRIPLE KILL"
                        : (killStreak == 4 ? "MEGA KILL" : "UNSTOPPABLE x" + killStreak));
                streakBannerTimer = 2.4f;
            }
            e.deathTimer = 0.80f;
            kills++;
            if (headshot) headshots++;
            int pts = (100 + e.type * 45) + (headshot ? 60 : 0);
            score += pts;
            if (score > highScore) {
                highScore = score;
                prefs.edit().putInt("high_score", highScore).apply();
            }

            // Free Fire Kill Rewards: +1 Gloo Wall every 3 kills!
            if (kills % 3 == 0) {
                glooCount = Math.min(9, glooCount + 1);
            }
            showKillFeed((headshot ? "HEADSHOT!  " : "KNOCKED  ") + src + "  (+" + pts + ")");
            spawnBurst(e.x, e.visualY + 1.0f, e.z, 14, 1.0f, 0.55f, 0.20f);

            if (gameMode == Level.MODE_CLASSIC_BR) {
                brAlive = Math.max(1, brAlive - 1);
                if (brAlive <= 1) {
                    triggerBooyah();
                }
            } else if (gameMode == Level.MODE_CLASH_TDM) {
                if (kills >= tdmTargetKills) {
                    triggerBooyah();
                } else {
                    toSpawnInWave++; // respawn enemy fighter to keep 4v4 action continuous!
                }
            }
        }
    }

    private void triggerBooyah() {
        screen = SCREEN_VICTORY;
        fireHeld = false;
        moveJoyX = 0f; moveJoyY = 0f;
        score += 500;
        if (score > highScore) {
            highScore = score;
            prefs.edit().putInt("high_score", highScore).apply();
        }
        sound.playBooyah();
    }

    // ================================================================ MODE LOGIC, SAFE ZONE & AI
    private void updateModeAndSpawning(float dt) {
        if (gameMode == Level.MODE_CLASSIC_BR) {
            // Smoothly shrink the Battle Royale Blue Safe Zone!
            if (zoneRadius > zoneTargetRadius) {
                zoneRadius = Math.max(zoneTargetRadius, zoneRadius - dt * 0.24f);
            }
            float dx = posX - zoneCenterX, dz = posZ - zoneCenterZ;
            outsideZone = (dx * dx + dz * dz) > (zoneRadius * zoneRadius);
            if (outsideZone) {
                zoneTickTimer -= dt;
                if (zoneTickTimer <= 0f) {
                    zoneTickTimer = 1.0f;
                    applyPlayerDamage(4, false);
                    showBanner("OUTSIDE SAFE ZONE! MOVE INSIDE!");
                }
            }
            // Simulated distant Battle Royale eliminations early in the match
            if (brSimDeathsLeft > 0 && brAlive > countAliveEnemies() + 2) {
                brSkirmishTimer -= dt;
                if (brSkirmishTimer <= 0f) {
                    brSkirmishTimer = 6.5f + rng.nextFloat() * 5.0f;
                    brSimDeathsLeft--;
                    brAlive = Math.max(countAliveEnemies() + 1, brAlive - 1);
                }
            }
        }

        if (toSpawnInWave > 0) {
            spawnCooldown -= dt;
            int cap = (gameMode == Level.MODE_CLASSIC_BR) ? 14 : (gameMode == Level.MODE_CLASH_TDM ? 5 : 10);
            if (spawnCooldown <= 0f && countAliveEnemies() < cap) {
                spawnEnemy();
                toSpawnInWave--;
                spawnCooldown = (gameMode == Level.MODE_CLASH_TDM) ? 1.1f : 0.65f;
            }
        } else if (gameMode == Level.MODE_SURVIVAL && countAliveEnemies() == 0) {
            hp = Math.min(maxHp, hp + 25);
            glooCount = Math.min(9, glooCount + 1);
            beginSurvivalWave(wave + 1);
        }
    }

    private int countAliveEnemies() {
        int c = 0;
        for (int i = 0; i < enemies.size(); i++) if (enemies.get(i).alive) c++;
        return c;
    }

    private void spawnEnemy() {
        List<float[]> sps = map.spawns;
        float[] chosen = sps.get(rng.nextInt(sps.size()));
        float bestD2 = -1f;
        for (int k = 0; k < 5; k++) {
            float[] cand = sps.get(rng.nextInt(sps.size()));
            float dx = cand[0] - posX, dz = cand[2] - posZ;
            float d2 = dx * dx + dz * dz;
            if (d2 > 110f && d2 > bestD2) {
                bestD2 = d2;
                chosen = cand;
            }
        }

        Enemy e = new Enemy();
        e.x = chosen[0] + (rng.nextFloat() - 0.5f) * 0.8f;
        e.y = chosen[1];
        e.visualY = e.y;
        e.z = chosen[2] + (rng.nextFloat() - 0.5f) * 0.8f;
        e.animPhase = rng.nextFloat() * 6.28f;
        e.strafeSign = rng.nextBoolean() ? 1f : -1f;
        e.strafeTimer = 1.2f + rng.nextFloat() * 1.8f;

        int r = rng.nextInt(100);
        if (r < 32) {
            e.type = 0; e.weaponType = W_MP40;    e.maxHp = 85f;  e.baseSpeed = 4.35f;
        } else if (r < 66) {
            e.type = 1; e.weaponType = W_SCAR;    e.maxHp = 100f; e.baseSpeed = 3.85f;
        } else if (r < 86) {
            e.type = 2; e.weaponType = W_SHOTGUN; e.maxHp = 125f; e.baseSpeed = 3.55f;
        } else {
            e.type = 3; e.weaponType = W_SCAR;    e.maxHp = 145f; e.baseSpeed = 4.05f;
        }
        e.hp = e.maxHp;
        e.yaw = (float) Math.atan2(posX - e.x, posZ - e.z);
        e.attackCd = 0.8f + rng.nextFloat() * 0.6f;
        enemies.add(e);
    }

    private void updateEnemies(float dt) {
        Iterator<Enemy> it = enemies.iterator();
        while (it.hasNext()) {
            Enemy e = it.next();
            if (e.hurtFlash > 0f) e.hurtFlash -= dt;
            if (e.muzzleFlash > 0f) e.muzzleFlash -= dt;
            if (e.recoilKick > 0f) e.recoilKick = Math.max(0f, e.recoilKick - dt * 5f);

            if (!e.alive) {
                e.deathAnim = Math.min(1f, e.deathAnim + dt * 3.8f);
                e.deathTimer -= dt;
                if (e.deathTimer <= 0f) it.remove();
                continue;
            }

            float dx = posX - e.x;
            float dy = (posY + 1.3f) - (e.y + 1.3f);
            float dz = posZ - e.z;
            float horizDist = (float) Math.sqrt(dx * dx + dz * dz);
            float dist3D = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (horizDist < 0.001f) horizDist = 0.001f;

            boolean los = dist3D < 44f && hasLineOfSight3D(
                    e.x, e.y + 1.42f - e.crouchBlend * 0.35f, e.z,
                    posX, getPlayerEyeY() - 0.12f, posZ);

            e.strafeTimer -= dt;
            if (e.strafeTimer <= 0f) {
                e.strafeSign = -e.strafeSign;
                e.strafeTimer = 1.3f + rng.nextFloat() * 1.8f;
            }
            e.crouchTimer -= dt;
            if (e.crouchTimer <= 0f) {
                e.wantCrouch = los && horizDist > 8f && horizDist < 26f && (rng.nextInt(100) < 28);
                e.crouchTimer = 1.6f + rng.nextFloat() * 2.0f;
            }
            e.crouchBlend += ((e.wantCrouch ? 1f : 0f) - e.crouchBlend) * Math.min(1f, dt * 8f);

            // Determine tactical goal velocity (smooth strafe, stair navigation, or Safe Zone push!)
            float goalX = posX, goalZ = posZ;
            if (gameMode == Level.MODE_CLASSIC_BR) {
                float zdx = e.x - zoneCenterX, zdz = e.z - zoneCenterZ;
                if (zdx * zdx + zdz * zdz > (zoneRadius * 0.92f) * (zoneRadius * 0.92f)) {
                    goalX = zoneCenterX;
                    goalZ = zoneCenterZ;
                }
            }
            // If player is on a different floor (|dy| > 1.8m) and no LOS, route toward nearest staircase!
            if (!los && Math.abs(posY - e.y) > 1.8f && !map.stairs.isEmpty()) {
                Level.StairRamp nearSt = null;
                float bestS = 1e9f;
                for (int s = 0; s < map.stairs.size(); s++) {
                    Level.StairRamp st = map.stairs.get(s);
                    float sx = (st.x0 + st.x1) * 0.5f, sz = (st.z0 + st.z1) * 0.5f;
                    float d2 = (sx - e.x) * (sx - e.x) + (sz - e.z) * (sz - e.z);
                    if (d2 < bestS) { bestS = d2; nearSt = st; }
                }
                if (nearSt != null) {
                    goalX = (nearSt.x0 + nearSt.x1) * 0.5f;
                    goalZ = (nearSt.z0 + nearSt.z1) * 0.5f;
                }
            }

            float gdx = goalX - e.x, gdz = goalZ - e.z;
            float gDist = (float) Math.sqrt(gdx * gdx + gdz * gdz);
            float dirX = gDist > 0.05f ? gdx / gDist : 0f;
            float dirZ = gDist > 0.05f ? gdz / gDist : 0f;

            float wishVx = 0f, wishVz = 0f;
            float preferredDist = (e.weaponType == W_SHOTGUN) ? 4.5f : (e.type == 0 ? 7.0f : 12.5f);
            float moveSpd = e.baseSpeed * (1f - e.crouchBlend * 0.38f);

            if (los) {
                float px = -dirZ * e.strafeSign, pz = dirX * e.strafeSign;
                if (horizDist > preferredDist + 2.5f) {
                    wishVx = (dirX * 0.82f + px * 0.42f) * moveSpd;
                    wishVz = (dirZ * 0.82f + pz * 0.42f) * moveSpd;
                } else if (horizDist < preferredDist - 2.0f) {
                    wishVx = (-dirX * 0.50f + px * 0.78f) * moveSpd;
                    wishVz = (-dirZ * 0.50f + pz * 0.78f) * moveSpd;
                } else {
                    wishVx = px * moveSpd * 0.72f;
                    wishVz = pz * moveSpd * 0.72f;
                }
            } else {
                // Smooth obstacle-steering whisker feelers so enemies flow smoothly around houses/doors!
                float baseAng = (float) Math.atan2(dirX, dirZ);
                float[] offsets = {0f, 0.52f, -0.52f, 1.05f, -1.05f, 1.65f, -1.65f};
                for (int k = 0; k < offsets.length; k++) {
                    float a = baseAng + offsets[k];
                    float tx = (float) Math.sin(a), tz = (float) Math.cos(a);
                    if (!collides3D(e.x + tx * 0.75f, e.y, e.z + tz * 0.75f, 0.34f, 1.6f, e)) {
                        wishVx = tx * moveSpd;
                        wishVz = tz * moveSpd;
                        break;
                    }
                }
            }

            // Smooth velocity & yaw interpolation (eliminates ALL robotic twitching!)
            e.vx += (wishVx - e.vx) * Math.min(1f, dt * 8.5f);
            e.vz += (wishVz - e.vz) * Math.min(1f, dt * 8.5f);

            float nx = e.x + e.vx * dt;
            if (!collides3D(nx, e.y, e.z, 0.34f, 1.6f, e)) e.x = nx; else e.vx *= -0.2f;
            float nz = e.z + e.vz * dt;
            if (!collides3D(e.x, e.y, nz, 0.34f, 1.6f, e)) e.z = nz; else e.vz *= -0.2f;

            // Smooth vertical support & gravity on stairs / balconies!
            float supY = computeSupportY(e.x, e.y, e.z, false);
            if (supY >= e.y - 0.65f) {
                e.y = supY;
            } else {
                e.y = Math.max(supY, e.y - 11.5f * dt);
            }
            e.visualY += (e.y - e.visualY) * Math.min(1f, dt * 14f);

            float spd = (float) Math.sqrt(e.vx * e.vx + e.vz * e.vz);
            float normSpd = clamp(spd / 4.3f, 0f, 1.1f);
            e.speedBlend += (normSpd - e.speedBlend) * Math.min(1f, dt * 9f);
            e.animPhase += dt * (2.2f + spd * 1.65f);

            // Smooth shortest-angle yaw + vertical aimPitch!
            float targetYaw = los ? (float) Math.atan2(dx, dz)
                    : (spd > 0.25f ? (float) Math.atan2(e.vx, e.vz) : (float) Math.atan2(dx, dz));
            e.yaw = wrapAngle(e.yaw + wrapAngle(targetYaw - e.yaw) * Math.min(1f, dt * 9.5f));
            float targetPitch = los ? clamp((float) Math.atan2(dy, horizDist), -0.65f, 0.65f) : 0f;
            e.aimPitch += (targetPitch - e.aimPitch) * Math.min(1f, dt * 8f);

            // Ranged firearm combat (ALL enemies shoot their 2-handed weapons!)
            e.attackCd -= dt;
            if (los && e.attackCd <= 0f) {
                e.attackCd = (e.weaponType == W_MP40) ? (0.55f + rng.nextFloat() * 0.35f)
                           : (e.weaponType == W_SHOTGUN ? (1.05f + rng.nextFloat() * 0.45f)
                           : (0.72f + rng.nextFloat() * 0.40f));
                e.muzzleFlash = 0.08f;
                e.recoilKick = 1.0f;

                // Check if Gloo Wall intercepts enemy shot!
                float rdx = dx / dist3D, rdy = dy / dist3D, rdz = dz / dist3D;
                GlooWall[] hitGloo = new GlooWall[1];
                float hitT = raycastWorld3D(e.x, e.visualY + 1.38f, e.z, rdx, rdy, rdz, dist3D, hitGloo);

                Tracer tr = new Tracer();
                tr.x0 = e.x + (float) Math.sin(e.yaw) * 0.55f;
                tr.y0 = e.visualY + 1.34f - e.crouchBlend * 0.35f;
                tr.z0 = e.z + (float) Math.cos(e.yaw) * 0.55f;

                if (hitGloo[0] != null && hitT < dist3D - 0.2f) {
                    hitGloo[0].hp -= 18f;
                    hitGloo[0].hitFlash = 0.14f;
                    tr.x1 = e.x + rdx * hitT; tr.y1 = e.visualY + 1.38f + rdy * hitT; tr.z1 = e.z + rdz * hitT;
                } else {
                    tr.x1 = posX + (rng.nextFloat() - 0.5f) * 0.45f;
                    tr.y1 = getPlayerEyeY() - 0.25f + (rng.nextFloat() - 0.5f) * 0.35f;
                    tr.z1 = posZ + (rng.nextFloat() - 0.5f) * 0.45f;

                    float hitProb = clamp(0.60f - dist3D * 0.012f - (crouching ? 0.14f : 0f)
                            - (drivingVehicle != null ? 0.20f : 0f), 0.14f, 0.65f);
                    if (rng.nextFloat() < hitProb) {
                        int rawDmg = (e.type == 3) ? 14 : (e.weaponType == W_SHOTGUN && dist3D < 8f ? 15 : 9);
                        applyPlayerDamage(rawDmg, rng.nextInt(100) < 15);
                    }
                }
                tr.maxLife = 0.085f;
                tr.life = tr.maxLife;
                tr.r = 1.0f; tr.g = 0.36f; tr.b = 0.24f;
                tracers.add(tr);
            }
        }
    }

    private void applyPlayerDamage(int rawDmg, boolean headshot) {
        if (drivingVehicle != null) {
            drivingVehicle.hp -= rawDmg * 1.4f;
            rawDmg = Math.max(2, rawDmg / 2);
            if (drivingVehicle.hp <= 0f) {
                spawnBurst(drivingVehicle.x, 0.9f, drivingVehicle.z, 22, 1.0f, 0.5f, 0.15f);
                vehicles.remove(drivingVehicle);
                drivingVehicle = null;
            }
        }
        float mult = 1f;
        if (headshot && helmetLevel > 0 && helmetHp > 0f) {
            mult = 1f - (0.20f + helmetLevel * 0.12f);
            helmetHp = Math.max(0f, helmetHp - rawDmg * 1.4f);
            if (helmetHp <= 0f) helmetLevel = 0;
        } else if (!headshot && vestLevel > 0 && vestHp > 0f) {
            mult = 1f - (0.15f + vestLevel * 0.13f);
            vestHp = Math.max(0f, vestHp - rawDmg * 1.2f);
            if (vestHp <= 0f) vestLevel = 0;
        }
        int finalDmg = Math.max(2, Math.round(rawDmg * mult));
        hp -= finalDmg;
        hurtFlashTimer = 0.28f;
        screenShake = Math.min(0.45f, screenShake + 0.16f);
        sound.playHurt();

        if (hp <= 0) {
            if (gameMode == Level.MODE_CLASH_TDM) {
                // In Clash TDM, enemy team scores 1 point & player respawns at base!
                tdmEnemyScore++;
                if (tdmEnemyScore >= tdmTargetKills) {
                    hp = 0;
                    screen = SCREEN_GAMEOVER;
                    fireHeld = false;
                } else {
                    hp = maxHp;
                    posX = map.playerX; posY = map.playerY; posZ = map.playerZ;
                    yaw = map.playerYaw;
                    glooCount = Math.max(glooCount, 2);
                    showBanner("RESPAWNED  \u2022  SCORE " + kills + " - " + tdmEnemyScore);
                }
            } else {
                hp = 0;
                screen = SCREEN_GAMEOVER;
                fireHeld = false;
                moveJoyX = 0f; moveJoyY = 0f;
            }
        }
    }

    private void updateGlooWalls(float dt) {
        Iterator<GlooWall> it = glooWalls.iterator();
        while (it.hasNext()) {
            GlooWall gw = it.next();
            gw.deployScale = Math.min(1f, gw.deployScale + dt * 9f);
            if (gw.hitFlash > 0f) gw.hitFlash -= dt;
            gw.life -= dt;
            if (gw.hp <= 0f || gw.life <= 0f) {
                spawnBurst(gw.x, gw.y + 1.0f, gw.z, 14, 0.28f, 0.92f, 1.0f);
                it.remove();
            }
        }
    }

    private void updatePickups(float dt) {
        for (int i = 0; i < pickups.size(); i++) {
            Pickup p = pickups.get(i);
            p.spin += dt * 2.3f;
            if (!p.active) {
                p.respawnTimer -= dt;
                if (p.respawnTimer <= 0f) p.active = true;
                continue;
            }
            if (drivingVehicle != null) continue;
            float dx = posX - p.x, dz = posZ - p.z;
            if (dx * dx + dz * dz < 1.15f * 1.15f && Math.abs(posY - p.y) < 1.25f) {
                boolean taken = true;
                switch (p.type) {
                    case Level.PK_MEDKIT:
                        if (hp < maxHp) { hp = Math.min(maxHp, hp + 45); showBanner("+45 HP"); }
                        else if (medkitCount < 5) { medkitCount++; showBanner("MEDKIT STORED (x" + medkitCount + ")"); }
                        else taken = false;
                        break;
                    case Level.PK_AMMO:
                        reserveAmmo[W_SHOTGUN] += 10;
                        reserveAmmo[W_MP40] += 60;
                        reserveAmmo[W_SCAR] += 60;
                        reserveAmmo[W_AWM] += 8;
                        showBanner("+AMMO RESUPPLY");
                        break;
                    case Level.PK_SHOTGUN:
                        equipLootWeapon(W_SHOTGUN, 20, "M1887 SHOTGUN EQUIPPED!");
                        break;
                    case Level.PK_MP40:
                        equipLootWeapon(W_MP40, 90, "MP40 SMG EQUIPPED!");
                        break;
                    case Level.PK_SCAR:
                        equipLootWeapon(W_SCAR, 90, "SCAR ASSAULT RIFLE EQUIPPED!");
                        break;
                    case Level.PK_AWM:
                        equipLootWeapon(W_AWM, 15, "AWM SNIPER RIFLE EQUIPPED!");
                        break;
                    case Level.PK_GLOO:
                        if (glooCount < 9) {
                            glooCount = Math.min(9, glooCount + 2);
                            showBanner("+2 GLOO WALL SHIELDS!");
                        } else taken = false;
                        break;
                    case Level.PK_VEST:
                        if (vestLevel < 3 || vestHp < 95f) {
                            vestLevel = Math.min(3, vestLevel + 1);
                            vestHp = 100f;
                            showBanner("ARMOR VEST LV." + vestLevel + " EQUIPPED!");
                        } else taken = false;
                        break;
                    case Level.PK_HELMET:
                        if (helmetLevel < 3 || helmetHp < 95f) {
                            helmetLevel = Math.min(3, helmetLevel + 1);
                            helmetHp = 100f;
                            showBanner("BALLISTIC HELMET LV." + helmetLevel + " EQUIPPED!");
                        } else taken = false;
                        break;
                }
                if (taken) {
                    p.active = false;
                    p.respawnTimer = (gameMode == Level.MODE_CLASSIC_BR) ? 28f : 14f;
                    pickupFlashTimer = 0.28f;
                    sound.playPickup();
                }
            }
        }
    }

    private void equipLootWeapon(int w, int bonusReserve, String msg) {
        boolean firstTime = !owned[w];
        owned[w] = true;
        if (firstTime) magAmmo[w] = MAG_SIZE[w];
        reserveAmmo[w] += bonusReserve;
        if (firstTime) selectWeapon(w);
        showBanner(msg);
    }

    private void spawnBurst(float x, float y, float z, int count, float r, float g, float b) {
        for (int i = 0; i < count; i++) {
            Particle pt = new Particle();
            pt.x = x; pt.y = y; pt.z = z;
            pt.vx = (rng.nextFloat() - 0.5f) * 4.4f;
            pt.vy = 0.8f + rng.nextFloat() * 3.2f;
            pt.vz = (rng.nextFloat() - 0.5f) * 4.4f;
            pt.maxLife = 0.24f + rng.nextFloat() * 0.28f;
            pt.life = pt.maxLife;
            pt.size = 0.055f + rng.nextFloat() * 0.045f;
            pt.r = r; pt.g = g; pt.b = b;
            particles.add(pt);
        }
    }

    private void updateTracersAndParticles(float dt) {
        for (int i = tracers.size() - 1; i >= 0; i--) {
            Tracer t = tracers.get(i);
            t.life -= dt;
            if (t.life <= 0f) tracers.remove(i);
        }
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle p = particles.get(i);
            p.life -= dt;
            if (p.life <= 0f) { particles.remove(i); continue; }
            p.vy -= 9.5f * dt;
            p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
            if (p.y < 0.04f) { p.y = 0.04f; p.vy = -p.vy * 0.3f; }
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static float wrapAngle(float a) {
        while (a > Math.PI) a -= (float) (Math.PI * 2.0);
        while (a < -Math.PI) a += (float) (Math.PI * 2.0);
        return a;
    }
}
