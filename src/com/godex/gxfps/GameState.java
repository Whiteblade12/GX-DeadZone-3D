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
    public static final int SCREEN_VICTORY = 5; // BRAVO WIN!
    public static final int SCREEN_SPLASH = 6;   // GX Studio logo
    public static final int SCREEN_LOADING = 7;  // tips + loading bar
    public static final int SCREEN_SETTINGS = 8; // HUD customizer / sensitivity
    public static final int SCREEN_LAN = 9;      // LAN lobby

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

    public int playerHuman = 0;       // v10: selected hero (Heroes.*), persisted as "hero"
    public int ownedHeroes = Heroes.freeMask();
    public int heroPreview = -1;      // v10: hero shown in the lobby while browsing the HEROES screen
    public int[] botPool = {1, 3, 5, 7, 9, 12, 17};   // v10: heroes the bots of this match wear (renderer loads only these)
    public float skillCd = 0f, skillT = 0f, skillFlash = 0f, scanT = 0f, decoyT = 0f, decoyX, decoyY, decoyZ;
    private float skillRegenAcc = 0f;
    public static class Enemy {
        public float overT, stuckT, detourT, detourA;   // v9 anti-stuck state
        public int human = -1;         // v9: which Blender/MPFB human model (assigned lazily by the renderer)
        public Enemy tgBot;            // v10: bots fight other bots (current bot target)
        public float tgScan, stunT, botSkillCd = 8f, botIronT;   // v10: target rescan, BIJLI stun, bot hero skill
        public float aiAcc;            // v7: accumulated dt for throttled far AI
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
        // ---- v6 battle royale bot state
        public String name = "Bot";
        public int team = 1;          // 0 = player's squad (LAN/squad BR), >=1 hostile
        public int airPhase;          // GameState.AIR_* (plane/freefall/chute) - ground AI paused while airborne
        public float vy;              // vertical speed while airborne
        public float jumpAt;          // plane progress (0..1) at which this bot jumps
        public float roamX, roamZ;    // current roam/loot goal
        public float roamTimer;
        public boolean engaged;       // fighting the player
        public float reaction;        // seconds before first shot after spotting (human-like delay)
        public float lastSeen;        // time since LOS to the player
        public float simTimer;        // coarse far-sim accumulator
        public int kills;
        public boolean dummy;         // training target (never moves / shoots)
        public float fightCd;         // bot-vs-bot skirmish cooldown
        // ---- v6 LAN replication
        public boolean remote;        // another human on the LAN (puppet)
        public boolean netBot;        // client-side puppet of a host-simulated bot
        public boolean friendly;      // on my team: never targeted by my shots
        public int netId;             // peer id (remote) or bot id (host)
        public float netTimer;        // seconds since last network update
        public float tx, ty, tz, tyaw;// interpolation targets
    }

    public static class Vehicle {
        public int type;              // 0 = Tactical 4x4 Jeep, 1 = Monster Sports Pickup
        public float x, y, z;
        public float yaw;
        public float speed;           // m/s signed
        public float steer;           // -1 .. +1
        public float wheelSpin;       // radians
        public float pitch, roll;     // v6: terrain-aligned body attitude
        public float hp = 400f, maxHp = 400f;
        public float lean;            // v7: two-wheeler lean / boat roll (radians)
        public float cannonCd;        // v7: tank cannon cooldown
        public float turretYaw;       // v7: tank turret (relative)
        public float bob;             // v7: boat bobbing phase
        public float tint;            // v7: random paint variation seed
        public boolean wrecked;       // v7: burnt-out shell
        public float burn;            // v7: smoke timer once badly damaged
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
        public boolean premium;        // airdrop loot (golden glow)
        public int value;              // v7: coin amount for PK_COIN
    }

    // ================================================================ v7 BHARAT BATTLE ROYALE SYSTEMS
    public static class Grenade {
        public int type;               // 0 frag, 1 smoke
        public float x, y, z, vx, vy, vz, fuse, spin;
        public boolean resting;
        public boolean byPlayer = true;
    }
    public static class SmokeCloud {
        public float x, y, z, life, maxLife = 20f, radius;
    }
    public static class Stash {
        public float x, y, z, yaw;
        public int tier;
        public boolean opened;
    }
    public static class Kiosk {
        public float x, y, z, yaw;
    }
    /** v8 BHARAT: street-food stall - eat the city's famous dish to heal and get a buff. */
    public static class FoodStall {
        public float x, y, z, yaw;
        public String city, state, food, foodHi;
        public int hp, buff;
        public float cooldown;        // per-player re-use timer (s)
    }
    public final List<FoodStall> foodStalls = new ArrayList<FoodStall>();
    public FoodStall nearStall;
    public static final int BUFF_NONE = 0, BUFF_SPEED = 1, BUFF_SHIELD = 2, BUFF_REGEN = 3, BUFF_JUMP = 4;
    public static final String[] BUFF_NAME = {"", "SPEED BOOST", "IRON BELLY SHIELD", "HEALTH REGEN", "SUPER JUMP"};
    public static final String[] BUFF_DESC = {"", "+25% run speed", "-35% damage taken", "+3 HP every second", "Jump 2x higher, no fall damage"};
    public static final float BUFF_DURATION = 60f, STALL_COOLDOWN = 75f;
    public int buffType = BUFF_NONE;
    public float buffTimer = 0f, buffFlash = 0f, regenAcc = 0f;
    public int foodsEaten = 0;
    public String lastFood = "";
    public final List<Grenade> grenades = new ArrayList<Grenade>();
    public final List<SmokeCloud> smokes = new ArrayList<SmokeCloud>();
    public final List<Stash> stashes = new ArrayList<Stash>();
    public final List<Kiosk> kiosks = new ArrayList<Kiosk>();
    public Rakshas rakshas;
    // QA hook (adb intent extras qa_x / qa_z / qa_rak): ground drop at a spot, early Rakshas near the player
    public static float qaX = -1f, qaZ = -1f, qaYaw = 0f;
    public static boolean qaRak = false;
    public static boolean qaChute = false;
    public static boolean qaGems = false;
    // v11 complexion (BGMI-style): multiplier on the hero's baked skin; only skin-tagged vertices are tinted
    public static final String[] SKIN_TONE_NAMES = {"DEFAULT", "FAIR", "WHEATISH", "MEDIUM", "TAN", "DUSKY", "DEEP"};
    public static final float[][] SKIN_TONES = {{1f, 1f, 1f}, {1.22f, 1.17f, 1.12f}, {1.10f, 1.03f, 0.92f}, {0.97f, 0.90f, 0.82f},
            {0.86f, 0.74f, 0.62f}, {0.70f, 0.57f, 0.48f}, {0.52f, 0.41f, 0.34f}};
    public int complexion = 0;
    public void setComplexion(int i) { complexion = Math.max(0, Math.min(SKIN_TONES.length - 1, i)); prefs.edit().putInt("complexion", complexion).apply(); }    // v11 QA: one gem of each tier in front of the player   // v10.2 QA: spawn under an open canopy 220 m up
    public static int qaVeh = -1;          // v10 QA: seat the player in this vehicle type + park a showroom row
    public static int qaSpeed = 1;      // QA only: extra simulation steps per frame (fast-forward a match)
    public int coins = 0, fragCount = 0, smokeCount = 0, grenadeMode = 0;
    public int coinsEarnedTotal = 0;
    /** v11 GX Store (gems wallet = {@link #gold}) */
    public Store store;
    public float coinFlash = 0f;
    public Stash nearStash;
    public Kiosk nearKiosk;
    public boolean shopOpen = false;
    public float shopMsgT = 0f;
    public String shopMsg = "";
    public int gold = 1000;            // persistent lobby currency (Gold Royale)
    public int chuteSkin = 0;          // equipped parachute skin
    public int ownedSkins = 1;         // bitmask
    public int lastGoldAward = 0;
    public static final int GLOO_CAP = 20, MED_CAP = 10, FRAG_CAP = 8, SMOKE_CAP = 6;

    /** Shop catalogue: {name, price, kind, arg}. kind: 0 weapon, 1 ammo, 2 med, 3 vest, 4 helmet, 5 walls, 6 frag, 7 smoke, 8 vehicle, 9 airdrop */
    public static final String[] SHOP_NAMES = {"SCAR ASSAULT RIFLE", "AWM SNIPER", "MP40 SMG", "M1887 SHOTGUN", "AMMO CRATE", "MEDKIT x2",
            "LV.3 ARMOR VEST", "LV.3 HELMET", "SHIELD WALL x3", "FRAG GRENADE x2", "SMOKE GRENADE x2",
            "MOTORCYCLE", "4x4 JEEP", "SPORTS CAR", "BATTLE TANK", "CALL AIRDROP"};
    public static final int[] SHOP_PRICE = {300, 650, 200, 220, 80, 120, 380, 320, 180, 160, 100, 380, 450, 650, 2500, 1200};
    public static final int[] SHOP_KIND = {0, 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 8, 8, 8, 9};
    public static final int[] SHOP_ARG = {3, 4, 2, 1, 0, 0, 0, 0, 0, 0, 0, VehicleTypes.MOTO, VehicleTypes.JEEP, VehicleTypes.SPORTS, VehicleTypes.TANK, 0};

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
    public float botDamageMul = 1f, botAccuracyMul = 1f;
    public float sensCam = 1f, sensAds = 1f;               // settings screen   // difficulty knobs (training/easy)
    public float lastShotTimer = 99f;                      // seconds since the player fired (bots hear gunfire)
    public BattleRoyale br;                                // v6 100-player director (Classic mode)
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

    // ---------------------------------------------------------------- v6 loading pipeline
    private final android.content.res.AssetManager assets;
    private static Level.MapDef cachedIsland;          // immutable world geometry, reused between matches
    public volatile float loadProgress = 0f;
    public volatile String loadStage = "";
    public volatile boolean awaitGpu = false;     // loader done, waiting for GameView upload
    public int tipIndex = 0;
    private Thread loader;

    // ---------------------------------------------------------------- v6 LAN + settings
    public final LanSession lan;
    public boolean lanMatch;                     // current match is a LAN match
    private int nextBotNetId = 1;
    public String playerName;
    public int graphicsQuality = 1;              // 0 smooth, 1 balanced, 2 ultra
    public boolean showFps = false;
    public SharedPreferences prefs() { return prefs; }
    public float splashTimer = 0f;
    public float lobbySpin = 0.35f;               // lobby showcase rotation (drag to spin)
    public int lobbyWeapon = W_SCAR;
    public float matchTime = 0f;
    public int damageDealt = 0;
    public float musicVol = 1f, sfxVol = 1f;

    public void saveSettings() {
        prefs.edit().putFloat("sens_cam", sensCam).putFloat("sens_ads", sensAds).putString("player_name", playerName)
                .putInt("gfx", graphicsQuality).putBoolean("fps", showFps)
                .putFloat("music_vol", musicVol).putFloat("sfx_vol", sfxVol).apply();
        if (sound != null) sound.setVolumes(musicVol, sfxVol);
    }

    public GameState(Context ctx, SoundEngine sound) {
        this.assets = ctx.getAssets();
        this.sound = sound;
        this.prefs = ctx.getSharedPreferences("gx_deadzone_ff_v4", Context.MODE_PRIVATE);
        this.highScore = prefs.getInt("high_score", 0);
        this.gold = prefs.getInt("gold", 1000);
        this.chuteSkin = prefs.getInt("chute_skin", 0);
        this.ownedSkins = prefs.getInt("owned_skins", 1) | 1;
        this.ownedHeroes = prefs.getInt("owned_heroes", 0) | Heroes.freeMask();
        this.playerHuman = Math.max(0, Math.min(Heroes.COUNT - 1, prefs.getInt("hero", 0)));
        if ((ownedHeroes & (1 << playerHuman)) == 0) playerHuman = 0;
        // v11: GOLD -> GEMS (same wallet key so balances carry over) + one-time GX Store launch gift
        if (!prefs.getBoolean("v11_gem_gift", false)) { gold += 500; prefs.edit().putBoolean("v11_gem_gift", true).putInt("gold", gold).apply(); }
        this.store = new Store(this, prefs);
        this.complexion = Math.max(0, Math.min(SKIN_TONES.length - 1, prefs.getInt("complexion", 0)));
        this.sensCam = prefs.getFloat("sens_cam", 1f);
        this.sensAds = prefs.getFloat("sens_ads", 1f);
        this.graphicsQuality = prefs.getInt("gfx", 1);
        this.showFps = prefs.getBoolean("fps", false);
        this.musicVol = prefs.getFloat("music_vol", 1f);
        this.sfxVol = prefs.getFloat("sfx_vol", 1f);
        if (sound != null) sound.setVolumes(musicVol, sfxVol);
        this.lan = new LanSession(ctx, this);
        this.playerName = prefs.getString("player_name", lan.myName);
        if (!prefs.contains("player_name")) prefs.edit().putString("player_name", playerName).apply();
        this.lan.myName = playerName;
        this.map = Level.buildMap(gameMode);
        this.screen = SCREEN_SPLASH;
        if (sound != null) sound.playScreenMusic(SCREEN_SPLASH);
    }

    public synchronized void selectMode(int mode) {
        if (mode < 0 || mode > 3) mode = 0;
        this.gameMode = mode;
    }

    /** Lobby START: show the tips/loading screen while the world is prepared on a worker thread. */
    public synchronized void requestStart() {
        if (screen == SCREEN_LOADING) return;
        screen = SCREEN_LOADING;
        loadProgress = 0f;
        loadStage = "Preparing match...";
        tipIndex = (int) (Math.random() * 1000);
        if (sound != null) sound.playScreenMusic(SCREEN_LOADING);
        final int mode = gameMode;
        loader = new Thread(new Runnable() {
            @Override public void run() {
                long t0 = System.currentTimeMillis();
                Level.MapDef m = null;
                try {
                    if (mode == Level.MODE_CLASSIC_BR) m = loadIsland();
                } catch (Throwable e) {
                    android.util.Log.e("GXDeadZone", "island load failed", e);
                    m = null;
                }
                if (m == null) {
                    loadStage = "Building arena...";
                    m = Level.buildMap(mode == Level.MODE_CLASSIC_BR ? Level.MODE_SURVIVAL : mode);
                }
                loadProgress = 0.92f;
                loadStage = "Spawning players...";
                // keep the tips readable for a moment even on fast phones
                long min = mode == Level.MODE_CLASSIC_BR ? 3800 : 2400;
                while (System.currentTimeMillis() - t0 < min) {
                    loadProgress = Math.min(0.99f, loadProgress + 0.004f);
                    try { Thread.sleep(30); } catch (InterruptedException ignored) {}
                }
                synchronized (GameState.this) {
                    map = m;
                    startNewGame();
                    // hold the loading screen until the GL thread has uploaded the world
                    awaitGpu = true;
                    screen = SCREEN_LOADING;
                    loadStage = "Streaming world to GPU...";
                    loadProgress = 0.97f;
                }
            }
        }, "gx-loader");
        loader.start();
    }

    private Level.MapDef loadIsland() throws Exception {
        if (cachedIsland != null) { loadProgress = 0.85f; return cachedIsland; }
        loadStage = "Loading BHARAT - India terrain...";
        loadProgress = 0.08f;
        Terrain t = Terrain.load(assets, "map/bharat_h.bin");
        if (t == null) return null;
        loadProgress = 0.30f;
        loadStage = "Raising 938 buildings...";
        Level.MapDef m = BigMap.build(assets, t);
        loadProgress = 0.82f;
        loadStage = "Planting 13,000 trees...";
        cachedIsland = m;
        return m;
    }

    /** Back to the premium lobby (light backdrop map so the lobby renders fast). */
    public synchronized void goToLobby() {
        if (lanMatch) { lanMatch = false; lan.close(); }
        screen = SCREEN_LOBBY;
        br = null;
        airPhase = AIR_NONE;
        enemies.clear();
        glooWalls.clear();
        map = Level.buildMap(Level.MODE_CLASSIC_BR);
        mapDirty = true;
        fireHeld = false;
        moveJoyX = moveJoyY = 0f;
        if (sound != null) { sound.stopWind(); sound.stopPlaneLoop(); sound.playScreenMusic(SCREEN_LOBBY); }
    }

    public synchronized void startNewGame() {
        if (map == null) map = Level.buildMap(gameMode);
        mapDirty = true;
        airPhase = AIR_NONE;
        proning = false; proneBlend = 0f; swimming = false;
        br = null;

        posX = map.playerX;
        posY = map.playerY;
        posZ = map.playerZ;
        velX = velY = velZ = 0f;
        onGround = true;
        zipLine = -1; zipNear = -1;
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
        matchTime = 0f;
        damageDealt = 0;
        deathCause = "";
        lastHitBy = "";
        finalRank = 0;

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
        grenades.clear(); smokes.clear(); stashes.clear(); kiosks.clear(); blasts.clear();
        airstrikes.clear(); skillCd = 8f; skillT = 0f; scanT = 0f; decoyT = 0f; leapNoFall = false;
        rollBotPool();
        rakshas = null; nearStash = null; nearKiosk = null; shopOpen = false;
        foodStalls.clear(); nearStall = null; buffType = BUFF_NONE; buffTimer = 0f; buffFlash = 0f; regenAcc = 0f; foodsEaten = 0; lastFood = "";
        coins = 0; coinsEarnedTotal = 0; fragCount = 0; smokeCount = 0; grenadeMode = 0; lastGoldAward = 0;
        for (int i = 0; i < map.stashes.size(); i++) {
            float[] a = map.stashes.get(i);
            Stash st = new Stash(); st.x = a[0]; st.y = a[1]; st.z = a[2]; st.yaw = a[3]; st.tier = (int) a[4];
            stashes.add(st);
        }
        for (int i = 0; i < map.kiosks.size(); i++) {
            float[] a = map.kiosks.get(i);
            Kiosk k = new Kiosk(); k.x = a[0]; k.y = a[1]; k.z = a[2]; k.yaw = a[3];
            kiosks.add(k);
        }
        if (map.big != null) {
            for (int i = 0; i < map.big.stalls.size(); i++) {
                BigMap.Stall bs = map.big.stalls.get(i);
                FoodStall f = new FoodStall();
                f.x = bs.x; f.y = bs.y; f.z = bs.z; f.yaw = bs.yaw;
                f.city = bs.poi.name; f.state = bs.poi.state; f.food = bs.poi.food; f.foodHi = bs.poi.foodHi;
                f.hp = bs.poi.foodHp; f.buff = bs.poi.buff;
                foodStalls.add(f);
            }
        }

        for (int i = 0; i < map.vehicles.size(); i++) {
            float[] vd = map.vehicles.get(i);
            Vehicle v = new Vehicle();
            v.type = VehicleTypes.clampType((int) vd[0]);
            v.x = vd[1]; v.z = vd[2]; v.yaw = vd[3]; v.y = vehGroundY(v.x, v.z, 1e4f);
            v.hp = v.maxHp = VehicleTypes.HP[v.type];
            v.bob = i * 0.73f;
            v.tint = (i * 37 % 100) / 100f;
            vehicles.add(v);
        }

        for (int i = 0; i < map.pickups.size(); i++) {
            float[] pk = map.pickups.get(i);
            Pickup p = new Pickup();
            p.type = (int) pk[0];
            p.x = pk[1]; p.y = pk[2]; p.z = pk[3];
            p.spin = i * 0.9f;
            if (p.type == Level.PK_COIN) {   // v11 gem tiers: bronze 55 %, silver 28 %, gold 13 %, diamond 4 %
                int r = (i * 7919 + 13) % 100, j = i * 53 % 9;
                p.value = r < 55 ? 40 + j * 2 : r < 83 ? 70 + j * 5 : r < 96 ? 150 + j * 10 : 300 + j * 25;
            }
            pickups.add(p);
        }

        if (!lanMatch) nextBotNetId = 1;
        if (gameMode == Level.MODE_CLASSIC_BR && map.big != null) {
            br = new BattleRoyale(this);
            if (lanMatch) { br.seed(lan.seed); br.netClient = !lan.isHost; }
            br.begin();
            for (int i = 0; i < enemies.size(); i++) enemies.get(i).netId = nextBotNetId++;
            owned[W_MP40] = false; magAmmo[W_MP40] = 0; reserveAmmo[W_MP40] = 0;
            currentWeapon = W_USP;
            vestLevel = 0; vestHp = 0f; helmetLevel = 0; helmetHp = 0f;
            // v7: Erangel starting kit - 10 GX Shield Walls + 5 medkits (+ grenades)
            glooCount = 10; medkitCount = 5; fragCount = 2; smokeCount = 2;
            if (!lanMatch) rakshas = new Rakshas(this);
            showBanner("BHARAT BATTLE ROYALE  \u2022  10 SHIELD WALLS + 5 MEDS  \u2022  TAP JUMP TO DIVE");
        } else if (gameMode == Level.MODE_TRAINING) {
            for (int w = 0; w < 5; w++) { owned[w] = true; magAmmo[w] = MAG_SIZE[w]; reserveAmmo[w] = 999; }
            currentWeapon = W_SCAR;
            vestLevel = 3; vestHp = 200f; helmetLevel = 3; helmetHp = 200f;
            glooCount = 9; medkitCount = 9; fragCount = 8; smokeCount = 6; coins = 5000;
            for (int i = 0; i < map.spawns.size(); i++) spawnDummy(map.spawns.get(i));
            showBanner("TRAINING GROUND  \u2022  INFINITE AMMO");
        } else if (gameMode == Level.MODE_CLASSIC_BR) {
            zoneCenterX = map.worldSize * 0.5f + (rng.nextFloat() - 0.5f) * 8f;
            zoneCenterZ = map.worldSize * 0.5f + (rng.nextFloat() - 0.5f) * 8f;
            zoneRadius = map.worldSize * 0.72f;
            zoneTargetRadius = 12.5f;
            brAlive = 25;         // You + 24 other Battle Royale fighters!
            brSimDeathsLeft = 10; // simulated distant skirmishes while 14 real 3D fighters spawn!
            toSpawnInWave = 14;
            spawnCooldown = 0.2f;
            showBanner("CLASSIC BATTLE ROYALE  \u2022  SURVIVE TO #1!");
        } else if (gameMode == Level.MODE_CLASH_TDM && lanMatch) {
            // 4v4 LAN: bots top BRAVO up to 4 (host only), humans spawn at their team base
            int bravoHumans = lan.myTeam == 1 ? 1 : 0;
            for (LanSession.Peer pr : lan.peers) if (pr.team == 1) bravoHumans++;
            toSpawnInWave = lan.isHost ? Math.max(0, 4 - bravoHumans) : 0;
            spawnCooldown = 0.5f;
            if (lan.myTeam == 1) {
                posX = map.worldSize - map.playerX; posZ = map.worldSize - map.playerZ;
                posY = groundY(posX, posZ);
                yaw = map.playerYaw + (float) Math.PI;
            }
            posX += (lan.myId % 4) * 1.4f - 2f;
            showBanner("LAN 4v4  \u2022  " + lan.teamName(lan.myTeam) + "  \u2022  FIRST TO " + LanSession.TDM_TARGET);
        } else if (gameMode == Level.MODE_CLASH_TDM) {
            toSpawnInWave = 5;
            spawnCooldown = 0.2f;
            showBanner("CLASH TDM  \u2022  FIRST TO " + tdmTargetKills + " KILLS!");
        } else {
            wave = 1;
            beginSurvivalWave(1);
        }

        screen = SCREEN_PLAYING;
        if (sound != null) sound.playScreenMusic(SCREEN_PLAYING);
    }

    private void beginSurvivalWave(int w) {
        wave = w;
        toSpawnInWave = 5 + w * 2;
        spawnCooldown = 0.5f;
        waveBannerTimer = 2.5f;
        showBanner("SURVIVAL WAVE " + w + "  \u2022  INCOMING SQUADS!");
    }

    public void showBanner(String txt) {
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
        if (zipLine >= 0) { zipDrop(); return; }               // v10: JUMP = let go of the zipline
        if (br != null && airPhase == AIR_PLANE) { br.jump(); return; }
        if (br != null && airPhase == AIR_FREEFALL) { br.openChute(); return; }
        if (airPhase != AIR_NONE) return;
        if (proning) { proning = false; crouching = true; return; }      // BGMI: jump from prone = get up
        if (crouching) { crouching = false; return; }
        if (onGround || coyoteTimer > 0f) {
            velY = (buffTimer > 0f && buffType == BUFF_JUMP) ? 9.4f : 5.95f;   // v8: super-jump food buff
            onGround = false;
            coyoteTimer = 0f;
            crouching = false;
            sound.playJump();
        }
    }

    public synchronized void toggleCrouch() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null || airPhase != AIR_NONE || swimming) return;
        if (proning) { proning = false; crouching = true; return; }
        crouching = !crouching;
        if (crouching) sprintLocked = false;
    }

    public synchronized void toggleProne() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null || airPhase != AIR_NONE || swimming) return;
        proning = !proning;
        if (proning) { crouching = false; sprintLocked = false; if (sound != null) sound.playProne(); }
    }

    public synchronized void toggleSprintLock() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null) return;
        sprintLocked = !sprintLocked;
        if (sprintLocked) {
            proning = false;
            crouching = false;
            scoped = false;
        }
    }

    public synchronized void toggleScope() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null || airPhase != AIR_NONE) return;
        scoped = !scoped;
        if (scoped) sprintLocked = false;
        if (sound != null) sound.playScope();
    }

    /** Context action: open airdrop crate when standing next to it. */
    public synchronized boolean tryOpenCrate() {
        if (br == null) return false;
        BattleRoyale.Airdrop d = br.nearestClosedDrop(posX, posZ, 2.6f);
        if (d == null) return false;
        if (br.netClient) lan.sendOpenCrate(br.drops.indexOf(d));
        br.openAirdrop(d);
        return true;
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

    /** GX Studio SHIELD WALL: a block wall that tears up out of the earth in front of the player. */
    public synchronized void deployGlooWall() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null || airPhase != AIR_NONE || swimming) return;
        if (glooCount <= 0) {
            showBanner("NO SHIELD WALLS LEFT!");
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
        gw.yaw = yaw + (float) Math.PI; // "GX STUDIO" face looks back at the player
        gw.deployScale = 0.0f;
        gw.hp = gw.maxHp = 320f;
        glooWalls.add(gw);

        if (glooWalls.size() > 8) glooWalls.remove(0);
        sound.playShieldRise();
        screenShake = Math.max(screenShake, 0.38f);
        // earth eruption: dirt chunks + dust
        spawnBurst(gx, gy + 0.2f, gz, 22, 0.42f, 0.33f, 0.22f);
        spawnBurst(gx, gy + 0.5f, gz, 12, 0.60f, 0.55f, 0.48f);
    }

    /** Enter or Exit a nearby 3D Jeep / Monster Pickup Truck! */
    public synchronized void toggleDrive() {
        if (screen != SCREEN_PLAYING) return;
        if (drivingVehicle != null) {
            // Hop out cleanly beside the driver's door!
            Vehicle v = drivingVehicle;
            float rx = (float) Math.cos(v.yaw), rz = -(float) Math.sin(v.yaw);
            float side = VehicleTypes.HALF_W[v.type] + 0.75f;
            float ox = v.x - rx * side, oz = v.z - rz * side;
            if (collides3D(ox, v.y + 0.2f, oz, 0.3f, 1.7f, null)) { ox = v.x + rx * side; oz = v.z + rz * side; }
            posX = clamp(ox, 1.2f, map.worldSize - 1.2f);
            posZ = clamp(oz, 1.2f, map.worldSize - 1.2f);
            posY = computeSupportY(posX, v.y + 0.6f, posZ, true);
            velX = velY = velZ = 0f;
            drivingVehicle = null;
            // v9: never drop the player inside a wall / rock / tree / the vehicle itself
            if (findFreeSpot(posX, posY, posZ, 0.34f, 1.68f, null, 5.0f, freeTmp)) {
                posX = freeTmp[0]; posZ = freeTmp[1];
                posY = Math.max(groundY(posX, posZ), computeSupportY(posX, posY + 0.3f, posZ, true));
            }
            sound.playPickup();
            showBanner("EXITED VEHICLE");
        } else if (nearbyVehicle != null) {
            drivingVehicle = nearbyVehicle;
            crouching = false;
            scoped = false;
            sprintLocked = false;
            reloading = false;
            sound.playPickup();
            showBanner("DRIVING " + VehicleTypes.NAME[drivingVehicle.type] + (VehicleTypes.hasCannon(drivingVehicle.type) ? "  \u2022  FIRE = CANNON" : "") + "!");
        }
    }

    /** Look rotation + Free Fire "Drag-Up Headshot" support when dragging Fire button! */
    public synchronized void addLookDelta(float dx, float dy, boolean fromFireButton) {
        if (screen != SCREEN_PLAYING) return;
        float sens = scoped ? 0.0024f * sensAds * (currentWeapon == W_AWM ? 0.55f : 1f) : 0.0046f * sensCam;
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
        if (screen == SCREEN_SPLASH) {
            splashTimer += dt;
            if (splashTimer > 6.0f) { screen = SCREEN_LOBBY; if (sound != null) sound.playScreenMusic(SCREEN_LOBBY); }
        }
        if (lan.active || screen == SCREEN_LAN) lan.update(dt);

        if (screen != SCREEN_PLAYING) return;

        matchTime += dt;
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
        if (zipLine >= 0) {
            updateZipline(dt);
            if (fireHeld) tryFirePlayerWeapon();
        } else if (drivingVehicle != null) {
            updateDrivingVehicle(dt);
        } else if (airPhase == AIR_NONE) {
            updatePlayerOnFoot(dt);
            if (fireHeld) tryFirePlayerWeapon();
        }
        lastShotTimer += dt;

        // Check nearest vehicle for contextual DRIVE button
        nearbyVehicle = null;
        if (drivingVehicle == null) {
            float best = 1e9f;
            for (int i = 0; i < vehicles.size(); i++) {
                Vehicle v = vehicles.get(i);
                if (v.wrecked) continue;
                float dx = posX - v.x, dz = posZ - v.z;
                if (dx * dx + dz * dz > 64f) continue;
                float c = (float) Math.cos(v.yaw), sn = (float) Math.sin(v.yaw);
                float lx = dx * c - dz * sn, lz = dx * sn + dz * c;
                float ex = Math.max(0f, Math.abs(lx) - VehicleTypes.HALF_W[v.type]);
                float ez = Math.max(0f, Math.abs(lz) - VehicleTypes.HALF_L[v.type]);
                float d = ex * ex + ez * ez;
                if (d < 1.9f * 1.9f && d < best && Math.abs(posY - v.y) < 2.2f) { best = d; nearbyVehicle = v; }
            }
        }

        // v10: nearest zipline tower for the contextual ZIPLINE button
        zipNear = -1;
        if (zipLine < 0 && drivingVehicle == null && airPhase == AIR_NONE && hp > 0 && map != null && !map.ziplines.isEmpty()) {
            for (int i = 0; i < map.ziplines.size() && zipNear < 0; i++) {
                float[] z = map.ziplines.get(i);
                for (int e = 0; e < 2; e++) {
                    float tx = z[8 + e * 3], ty = z[9 + e * 3], tz = z[10 + e * 3];
                    float ax = e == 0 ? z[0] : z[3], az = e == 0 ? z[2] : z[5];
                    // stand by the tower or right under the pulley
                    float d1 = (posX - tx) * (posX - tx) + (posZ - tz) * (posZ - tz);
                    float d2 = (posX - ax) * (posX - ax) + (posZ - az) * (posZ - az);
                    if ((d1 < 5.2f * 5.2f || d2 < 3.2f * 3.2f) && Math.abs(posY - ty) < 3.5f) { zipNear = i * 2 + e; break; }
                }
            }
        }

        updateGlooWalls(dt);
        updatePickups(dt);
        updateV7(dt);
        updateSkills(dt);
        updateModeAndSpawning(dt);
        updateEnemies(dt);
        try { updateTrain(dt); } catch (Throwable ex) { CrashGuard.recovered("train", ex); }
        updateTracersAndParticles(dt);
    }

    // ---------------------------------------------------------------- v10.2 VANDE BHARAT (always running, not boardable)
    public float trainHornCd, trainWarnCd;
    public float trainWarnFlash;                    // HUD: >0 while the player stands on the track ahead of the train
    private boolean trainWasMoving;
    private int trainLastCrossHorn = -1;
    private final float[] trq = new float[4];

    private void updateTrain(float dt) {
        Railway r = map != null ? map.railway : null;
        if (r == null) return;
        r.update(matchTime + 37f);
        if (trainHornCd > 0f) trainHornCd -= dt;
        if (trainWarnCd > 0f) trainWarnCd -= dt;
        if (trainWarnFlash > 0f) trainWarnFlash -= dt;
        float best = 1e18f, bx = 0f, bz = 0f;
        for (float[] c : r.car) {
            float dx = c[0] - posX, dz = c[2] - posZ, d = dx * dx + dz * dz;
            if (d < best) { best = d; bx = c[0]; bz = c[2]; }
        }
        float dist = (float) Math.sqrt(best);
        float rx = (float) Math.cos(yaw), rz = -(float) Math.sin(yaw);
        float pan = dist > 0.01f ? -((bx - posX) * rx + (bz - posZ) * rz) / dist : 0f;
        boolean horn = false;
        if (r.moving && !trainWasMoving) horn = true;               // departure whistle
        trainWasMoving = r.moving;
        if (r.moving) {
            float head = r.centre + r.dir * r.trainLen * 0.5f;
            for (int i = 0; i < r.crossings.size(); i++) {
                float a = (r.crossings.get(i)[3] - head) * r.dir;
                if (a > 28f && a < 48f && trainLastCrossHorn != i) { trainLastCrossHorn = i; horn = true; }
            }
            if (r.nearest(posX, posZ, trq) && Math.abs(trq[1]) < 6.5f && Math.abs(posY - trq[2]) < 6f) {
                float ahead = (trq[0] - head) * r.dir;
                if (ahead > -2f && ahead < 180f) {
                    horn = true;
                    trainWarnFlash = 0.4f;
                    if (trainWarnCd <= 0f) { showBanner("!! VANDE BHARAT APPROACHING - GET OFF THE TRACK !!"); trainWarnCd = 4f; }
                }
            }
        }
        if (horn && trainHornCd <= 0f && sound != null && dist < 420f) { sound.playTrainHorn(dist, pan); trainHornCd = 4.2f; }
        if (sound != null) {
            float v = dist < 240f ? 1f - dist / 240f : 0f;
            v = v * v * (r.moving ? 0.3f + 0.7f * r.speed / Railway.SPEED : 0.12f);
            sound.setTrainRumble(v * 0.95f, pan, 0.85f + 0.3f * r.speed / Railway.SPEED);
        }
        if (!r.moving || r.speed < 1.5f) return;
        // instant knockouts
        if (hp > 0 && airPhase == AIR_NONE) {
            if (drivingVehicle != null) {
                Vehicle v = drivingVehicle;
                float vr = Math.max(VehicleTypes.HALF_W[v.type], VehicleTypes.HALF_L[v.type] * 0.75f);
                if (r.carHit(v.x, v.y, v.z, vr, 1.8f) >= 0) { destroyVehicle(v, true); trainKnock(); }
            } else if (zipLine < 0 && r.carHit(posX, posY, posZ, 0.36f, 1.7f) >= 0) trainKnock();
        }
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            if (!e.alive || e.remote || e.netBot || e.dummy || e.airPhase != AIR_NONE) continue;
            if (r.carHit(e.x, e.y, e.z, 0.36f, 1.7f) < 0) continue;
            spawnBurst(e.x, e.y + 1f, e.z, 16, 0.8f, 0.1f, 0.08f);
            if (br != null) br.killBot(e, null, "VANDE BHARAT");
            else { e.alive = false; e.hp = 0f; e.deathAnim = 0.001f; e.deathTimer = 1.2f; }
            if (gameMode == Level.MODE_CLASH_TDM) toSpawnInWave++;
        }
        for (int i = 0; i < vehicles.size(); i++) {
            Vehicle v = vehicles.get(i);
            if (v.wrecked || v == drivingVehicle) continue;
            float vr = Math.max(VehicleTypes.HALF_W[v.type], VehicleTypes.HALF_L[v.type] * 0.75f);
            if (r.carHit(v.x, v.y, v.z, vr, 1.6f) >= 0) destroyVehicle(v, false);
        }
    }

    private void trainKnock() {
        if (hp <= 0 || screen != SCREEN_PLAYING) return;
        lastHitBy = "VANDE BHARAT"; lastHitTeam = 1;
        screenShake = 0.6f;
        spawnBurst(posX, posY + 1f, posZ, 22, 0.8f, 0.1f, 0.08f);
        if (sound != null) sound.playTrainHorn(0f, 0f);
        if (lanMatch || gameMode == Level.MODE_CLASH_TDM) { applyPlayerDamage(100000, true); return; }
        hp = 0;
        onPlayerKilled("VANDE BHARAT");
    }

    // ---------------------------------------------------------------- v10 ZIPLINES
    public int zipLine = -1, zipNear = -1;          // riding line index / nearest tower (line*2 + end)
    public float zipT, zipDir, zipSpeed, zipHoist, zipStartY, zipFallGrace;
    private final float[] zipTmp = new float[3];

    /** Destination city of the tower the player stands at (for the HUD button). */
    public String zipDestination() {
        if (zipNear < 0 || map == null || zipNear / 2 >= map.zipNames.size()) return "";
        String[] n = map.zipNames.get(zipNear / 2).split("\\|");
        return n.length < 2 ? "" : n[(zipNear & 1) == 0 ? 1 : 0];
    }
    public String zipRidingTo() {
        if (zipLine < 0 || map == null || zipLine >= map.zipNames.size()) return "";
        String[] n = map.zipNames.get(zipLine).split("\\|");
        return n.length < 2 ? "" : n[zipDir > 0f ? 1 : 0];
    }

    public synchronized void useZipline() {
        if (zipNear < 0 || zipLine >= 0 || drivingVehicle != null || airPhase != AIR_NONE || map == null) return;
        zipLine = zipNear / 2;
        boolean fromA = (zipNear & 1) == 0;
        zipT = fromA ? 0f : 1f; zipDir = fromA ? 1f : -1f;
        zipSpeed = 4f; zipHoist = 0f; zipStartY = posY;
        crouching = false; proning = false; scoped = false; reloading = false;
        velX = velY = velZ = 0f; onGround = false;
        if (sound != null) sound.playJump();
        showBanner("ZIPLINE TO " + zipRidingTo() + "  -  JUMP TO DROP");
    }

    private void zipDrop() {
        float[] z = map.ziplines.get(zipLine);
        float dx = (z[3] - z[0]) / z[7], dz = (z[5] - z[2]) / z[7];
        velX = dx * zipDir * zipSpeed * 0.55f; velZ = dz * zipDir * zipSpeed * 0.55f; velY = 0f;
        zipLine = -1; onGround = false;
        // a drop from the cable is a controlled fall: ~6 m of grace (a 10 m drop is safe, very high drops still hurt)
        fallPeakY = posY; zipFallGrace = 6f;
    }

    private void updateZipline(float dt) {
        if (map == null || zipLine >= map.ziplines.size() || hp <= 0f) { zipLine = -1; return; }
        float[] z = map.ziplines.get(zipLine);
        float L = z[7];
        if (zipHoist > 1f) {                        // lowering at the destination tower (0.7 s)
            zipHoist = Math.min(2f, zipHoist + dt * 1.45f);
            float k = (zipHoist - 1f); k = k * k * (3f - 2f * k);
            float gy = Math.max(groundY(posX, posZ), computeSupportY(posX, zipStartY, posZ, true));
            posY = zipStartY + (gy - zipStartY) * k;
            velX = velY = velZ = 0f; fallPeakY = posY;
            if (zipHoist >= 2f) {
                String dest = zipRidingTo();
                zipLine = -1; posY = gy; onGround = true; zipFallGrace = 40f;
                showBanner("WELCOME TO " + dest);
            }
            return;
        }
        if (zipHoist < 1f) {                        // step under the pulley (outside the lattice), then winched up
            zipHoist = Math.min(1f, zipHoist + dt * 1.1f);
            BigMap.zipPoint(z, zipT, zipTmp);
            if (zipHoist < 0.3f) {
                float kk = Math.min(1f, dt * 12f);
                posX += (zipTmp[0] - posX) * kk; posZ += (zipTmp[2] - posZ) * kk;
            } else {
                posX = zipTmp[0]; posZ = zipTmp[2];
                float k = (zipHoist - 0.3f) / 0.7f; k = k * k * (3f - 2f * k);
                posY = zipStartY + (zipTmp[1] - BigMap.ZIP_HANG - zipStartY) * k;
            }
        } else {
            // slope-driven: gravity along the cable + a minimum trolley speed; brakes near the far tower
            BigMap.zipPoint(z, Math.max(0f, Math.min(1f, zipT + zipDir * 0.01f)), zipTmp);
            float y1 = zipTmp[1];
            BigMap.zipPoint(z, zipT, zipTmp);
            float slope = (zipTmp[1] - y1) / (0.01f * L);           // + when going downhill
            float remain = (zipDir > 0f ? 1f - zipT : zipT) * L;
            float target = remain < 22f ? Math.max(4f, remain * 0.9f) : 26f;
            zipSpeed += (9.8f * slope * 1.4f + 6f) * dt;
            zipSpeed = Math.max(6f, Math.min(zipSpeed, target));
            zipT += zipDir * zipSpeed * dt / L;
            if (zipT <= 0f || zipT >= 1f) {         // arrived: the trolley lowers the rider to the ground
                zipT = Math.max(0f, Math.min(1f, zipT));
                BigMap.zipPoint(z, zipT, zipTmp);
                posX = zipTmp[0]; posZ = zipTmp[2];
                zipStartY = posY;
                zipHoist = 1.001f;
                return;
            }
            BigMap.zipPoint(z, zipT, zipTmp);
            posX = zipTmp[0]; posZ = zipTmp[2]; posY = zipTmp[1] - BigMap.ZIP_HANG;
        }
        velX = velY = velZ = 0f; onGround = false;
        fallPeakY = posY;
        float dx = (z[3] - z[0]) * zipDir, dz = (z[5] - z[2]) * zipDir;
        bodyYaw = (float) Math.atan2(dx, dz);
        playerSpeedBlend = 0f; isSprinting = false;
    }

    public float getPlayerEyeY() {
        return posY + 1.56f - crouchBlend * 0.48f;
    }

    // ---------------------------------------------------------------- v6 BGMI-style locomotion state
    public float bodyYaw = 3.14f;                // character facing (turns toward run direction in TPP)
    public boolean proning = false;
    public float proneBlend = 0f;                // 0..1 smooth prone
    public float moveInputMag = 0f;              // 0..1 analog stick deflection after curve
    public float slopeFactor = 1f;
    public boolean swimming = false;
    public float fallPeakY = 0f;                 // for fall damage
    public static final float SPD_WALK = 1.75f, SPD_JOG = 4.75f, SPD_SPRINT = 6.30f;
    public static final float SPD_CROUCH = 3.05f, SPD_PRONE = 1.15f, SPD_ADS = 2.55f, SPD_SWIM = 2.6f;

    private float smoothJx = 0f, smoothJy = 0f;

    private void updatePlayerOnFoot(float dt) {
        // v7: light input smoothing (~45 ms) so thumb jitter and direction flips feel fluid, BGMI-style
        float ik = Math.min(1f, dt * 22f);
        smoothJx += (moveJoyX - smoothJx) * ik;
        smoothJy += (moveJoyY - smoothJy) * ik;
        float jx = smoothJx;
        float jy = smoothJy;
        if (sprintLocked && Math.abs(jy) < 0.25f && Math.abs(jx) < 0.25f) jy = 1.0f; // sprint-lock (BGMI)
        if (sprintLocked && jy < -0.35f) sprintLocked = false;

        float rawMag = (float) Math.sqrt(jx * jx + jy * jy);
        // BGMI-like response: small dead zone, then a smooth curve - half stick = walk, full stick = jog
        float mag = rawMag < 0.08f ? 0f : Math.min(1f, (rawMag - 0.08f) / 0.86f);
        mag = mag * mag * (3f - 2f * mag) * 0.35f + mag * 0.65f;
        moveInputMag = mag;

        boolean aiming = scoped || fireHeld || muzzleTimer > 0f;
        swimming = inWater(posX, posZ) && posY <= SWIM_Y + 0.2f;
        if (swimming) { crouching = false; proning = false; }
        isSprinting = !crouching && !proning && !aiming && !swimming
                && (sprintLocked || (jy > 0.70f && rawMag > 0.92f && Math.abs(jx) < 0.55f));

        float topSpeed;
        if (swimming) topSpeed = SPD_SWIM;
        else if (proning) topSpeed = SPD_PRONE;
        else if (crouching) topSpeed = SPD_CROUCH;
        else if (scoped) topSpeed = SPD_ADS;
        else if (isSprinting) topSpeed = SPD_SPRINT;
        else topSpeed = mag < 0.55f ? SPD_WALK + (SPD_JOG - SPD_WALK) * (mag / 0.55f) * 0.35f : SPD_JOG;

        // Uphill slows, downhill speeds up a touch (terrain only)
        slopeFactor = 1f;
        if (map.terrain != null && onGround && rawMag > 0.05f) {
            float hx = map.terrain.height(posX + velX * 0.12f, posZ + velZ * 0.12f) - map.terrain.height(posX, posZ);
            float sp = Math.max(0.2f, (float) Math.sqrt(velX * velX + velZ * velZ) * 0.12f);
            float grade = hx / sp;
            slopeFactor = clamp(1f - grade * 0.55f, 0.62f, 1.08f);
        }
        topSpeed *= slopeFactor;
        if (!swimming) topSpeed *= buffSpeedMul() * skillSpeedMul();          // v8: food buff (vada pav power!)

        float fx = (float) Math.sin(yaw), fz = (float) Math.cos(yaw);
        // camera looks along +Z at yaw 0 -> screen-right is -X (v7 fix: strafe was mirrored)
        float rx = -(float) Math.cos(yaw), rz = (float) Math.sin(yaw);
        float wishVx = 0f, wishVz = 0f;
        if (rawMag > 0.08f) {
            float nx0 = jx / rawMag, ny0 = jy / rawMag;
            wishVx = (fx * ny0 + rx * nx0) * mag * topSpeed;
            wishVz = (fz * ny0 + rz * nx0) * mag * topSpeed;
            if (mag > 0f && mag * topSpeed < SPD_WALK * 0.6f && !proning) {
                float k = (SPD_WALK * 0.6f) / Math.max(0.01f, mag * topSpeed);
                wishVx *= k; wishVz *= k;
            }
        }

        // Responsive ramp-up (~0.18 s), firmer braking, light air control
        float wishSp = (float) Math.sqrt(wishVx * wishVx + wishVz * wishVz);
        float curSp = (float) Math.sqrt(velX * velX + velZ * velZ);
        float accel = !onGround && !swimming ? 2.2f : (wishSp > curSp ? 9.5f : 12.0f);
        // direction reversal: blend through a short arc instead of snapping (no ugly pirouette/skid)
        if (curSp > 1.5f && wishSp > 0.5f) {
            float dot = (velX * wishVx + velZ * wishVz) / (curSp * wishSp);
            if (dot < -0.2f) accel *= 0.75f;
        }
        velX += (wishVx - velX) * Math.min(1f, dt * accel);
        velZ += (wishVz - velZ) * Math.min(1f, dt * accel);

        // Body yaw: in TPP free-run the character turns to face the run direction; aiming/FPP = strafe with camera
        float horizSpeed = (float) Math.sqrt(velX * velX + velZ * velZ);
        float targetBody = yaw;
        boolean freeRun = tppBlend > 0.5f && !aiming && !proning && horizSpeed > 0.6f && rawMag > 0.08f;
        if (freeRun) targetBody = (float) Math.atan2(velX, velZ);
        float turnRate = freeRun ? 8.0f : 16f;
        bodyYaw += wrapAngle(targetBody - bodyYaw) * Math.min(1f, dt * turnRate);

        float targetSpeedBlend = clamp(horizSpeed / 6.0f, 0f, 1.15f);
        playerSpeedBlend += (targetSpeedBlend - playerSpeedBlend) * Math.min(1f, dt * 9f);
        float leanTarget = freeRun ? clamp(wrapAngle(targetBody - bodyYaw) * 0.18f, -0.14f, 0.14f) : clamp(-jx * 0.08f, -0.10f, 0.10f);
        playerLean += (leanTarget - playerLean) * Math.min(1f, dt * 7f);
        if (horizSpeed > 0.15f && (onGround || swimming)) {
            float cadence = proning ? 2.6f + horizSpeed * 2.2f : 4.8f + horizSpeed * 1.45f;
            playerAnimPhase += dt * cadence;
            walkBobPhase += dt * (5.5f + horizSpeed * 1.1f);
            walkBobAmp = Math.min(1f, walkBobAmp + dt * 6f);
        } else {
            walkBobAmp = Math.max(0f, walkBobAmp - dt * 7f);
        }

        float prTarget = proning ? 1f : 0f;
        proneBlend += (prTarget - proneBlend) * Math.min(1f, dt * 6f);

        // Horizontal slide-collision (with slide-along on the free axis)
        float radius = proning ? 0.30f : 0.34f;
        float charH = proning ? 0.55f : (crouching ? 1.12f : 1.68f);
        // v9 anti-stuck: if we already overlap something (spawn, vehicle exit, gloo wall, bot, prop) let the
        // player move out freely for a moment, then push out to the nearest free spot.
        boolean overlapping = collides3D(posX, posY, posZ, radius, charH, null);
        float px0 = posX, pz0 = posZ;
        float nx = posX + velX * dt;
        boolean bx = !overlapping && collides3D(nx, posY, posZ, radius, charH, null);
        if (!bx) posX = nx;
        float nz = posZ + velZ * dt;
        boolean bz = !overlapping && collides3D(posX, posY, nz, radius, charH, null);
        if (!bz) posZ = nz;
        if (bx && bz) {
            // blocked on both axes (corner / round tree or rock): slide around it with whisker probes
            float sp = (float) Math.sqrt(velX * velX + velZ * velZ);
            if (sp > 0.6f) {
                float base = (float) Math.atan2(velX, velZ);
                for (int k = 0; k < SLIDE_ANG.length; k++) {
                    float a = base + SLIDE_ANG[k];
                    float sx = posX + (float) Math.sin(a) * sp * 0.8f * dt, sz = posZ + (float) Math.cos(a) * sp * 0.8f * dt;
                    if (!collides3D(sx, posY, sz, radius, charH, null)) { posX = sx; posZ = sz; break; }
                }
            }
        }
        if (bx) velX *= -0.05f;
        if (bz) velZ *= -0.05f;
        if (overlapping) {
            overlapT += dt;
            if (overlapT > 0.25f && findFreeSpot(posX, posY, posZ, radius, charH, null, 4.0f, freeTmp)) {
                posX = freeTmp[0]; posZ = freeTmp[1];
                posY = Math.max(posY, computeSupportY(posX, posY + 0.3f, posZ, true));
                overlapT = 0f;
            }
        } else {
            overlapT = 0f;
        }
        // v9: wedged with input held but no progress for 2 s and every direction blocked -> relocate
        float moved = Math.abs(posX - px0) + Math.abs(posZ - pz0);
        if (horizSpeed > 1.0f && moved < 0.002f) {
            noProgressT += dt;
            if (noProgressT > 2.0f) {
                noProgressT = 0f;
                boolean anyFree = false;
                for (int k = 0; k < 8 && !anyFree; k++) {
                    double a = k * Math.PI / 4;
                    anyFree = !collides3D(posX + (float) Math.sin(a) * 0.35f, posY, posZ + (float) Math.cos(a) * 0.35f, radius, charH, null);
                }
                if (!anyFree && findFreeSpot(posX, posY, posZ, radius, charH, null, 5.0f, freeTmp)) {
                    posX = freeTmp[0]; posZ = freeTmp[1];
                    posY = Math.max(posY, computeSupportY(posX, posY + 0.3f, posZ, true));
                }
            }
        } else {
            noProgressT = 0f;
        }

        // Vertical
        if (swimming) {
            velY = 0f;
            posY += (SWIM_Y - posY) * Math.min(1f, dt * 6f);
            onGround = false;
            coyoteTimer = 0f;
            fallPeakY = posY;
            return;
        }
        velY -= 15.8f * dt;
        float nextY = posY + velY * dt;
        if (velY > 0f && hitsCeilingSlab(posX, nextY + charH, posZ)) { velY = 0f; nextY = posY; }
        if (!onGround) fallPeakY = Math.max(fallPeakY, posY);

        float supportY = computeSupportY(posX, posY, posZ, true);
        // Ground snapping: stick to slopes while walking downhill instead of hopping
        float snap = onGround && velY <= 0.01f ? 0.45f : 0.04f;
        if (nextY <= supportY + snap && velY <= 0.6f && supportY - posY <= 0.68f) {
            boolean wasAir = !onGround;
            posY = supportY;
            if (wasAir) onLanded(fallPeakY - posY);
            velY = 0f;
            onGround = true;
            coyoteTimer = 0.12f;
            fallPeakY = posY;
        } else {
            posY = nextY;
            if (posY < supportY - 0.05f && supportY - posY < 0.9f) { posY = supportY; velY = Math.max(0f, velY); }
            onGround = false;
            if (coyoteTimer > 0f) coyoteTimer -= dt;
        }
        // v9: terrain is solid - never end up under the ground on steep slopes / after fast moves
        float terr = groundY(posX, posZ);
        if (posY < terr - 0.02f) {
            posY = terr; velY = Math.max(0f, velY);
            onGround = true; coyoteTimer = 0.12f; fallPeakY = posY;
        }
    }

    // ---- v9 collision helpers
    private static final float[] SLIDE_ANG = {0.6f, -0.6f, 1.15f, -1.15f, 1.57f, -1.57f};
    private final float[] freeTmp = new float[2];
    private float overlapT = 0f, noProgressT = 0f;
    /** Rock collider radius factor (visual boulder reaches ~1.0-1.2 x scale). */
    public static final float ROCK_R = 1.08f;

    /** Height of a boulder's (ellipsoid cap) surface at xz, or -1e9 when outside its footprint. */
    public static float rockTopAt(Level.EnvProp pr, float x, float z) {
        float s = pr.scale, R = ROCK_R * s;
        float dx = x - pr.x, dz = z - pr.z;
        float d2 = (dx * dx + dz * dz) / (R * R);
        if (d2 >= 1f) return -1e9f;
        return pr.y + s * (0.25f + 0.95f * (float) Math.sqrt(1f - d2));
    }

    /** Nearest collision-free spot around (x,z) by spiral search (never onto roofs more than 1 m above). */
    public boolean findFreeSpot(float x, float y, float z, float r, float h, Enemy self, float maxR, float[] out) {
        if (!collides3D(x, y, z, r, h, self)) { out[0] = x; out[1] = z; return true; }
        for (float rad = 0.2f; rad <= maxR; rad += 0.2f) {
            int n = Math.max(8, (int) (rad * 12f));
            for (int k = 0; k < n; k++) {
                double a = (k + (rad * 3.7f)) * 2.0 * Math.PI / n;
                float px = x + (float) Math.sin(a) * rad, pz = z + (float) Math.cos(a) * rad;
                float py = computeSupportY(px, y + 0.3f, pz, false);
                if (py - y > 1.0f) continue;
                if (!collides3D(px, Math.max(py, y - 0.6f), pz, r, h, self)) { out[0] = px; out[1] = pz; return true; }
            }
        }
        return false;
    }

    /** Landing: fall damage beyond ~6 m like BGMI, camera dip + dust. */
    private void onLanded(float fallH) {
        fallH -= zipFallGrace; zipFallGrace = 0f;           // v10: zipline drop / arrival is a controlled descent
        if (fallH > 1.2f) {
            screenShake = Math.max(screenShake, Math.min(0.5f, fallH * 0.05f));
            if (sound != null) sound.playLand();
        }
        boolean leap = leapNoFall; leapNoFall = false;
        if (fallH > 6.5f && airPhase == AIR_NONE && !leap && !(buffTimer > 0f && buffType == BUFF_JUMP && fallH < 16f)) {
            int dmg = (int) ((fallH - 6.5f) * 9f);
            if (dmg > 0) applyEnvironmentDamage(dmg, "FALL");
        }
    }

    public static final int AIR_NONE = 0, AIR_PLANE = 1, AIR_FREEFALL = 2, AIR_CHUTE = 3;
    public int airPhase = AIR_NONE;

    /** Damage that ignores armour (fall, zone, explosion). */
    public void applyEnvironmentDamage(int dmg, String src) {
        hp -= dmg;
        hurtFlashTimer = 0.35f;
        if (hp <= 0) {
            hp = 0;
            onPlayerKilled(src);
        }
    }

    private void updateDrivingVehicle(float dt) {
        Vehicle v = drivingVehicle;
        int T = v.type;
        float throttle = moveJoyY;
        float steerIn = moveJoyX;
        boolean water = VehicleTypes.isWater(T);
        boolean twoW = VehicleTypes.isTwoWheel(T);

        v.steer += (steerIn - v.steer) * Math.min(1f, dt * (twoW ? 6f : 8f));
        float maxFwd = VehicleTypes.MAX_FWD[T];
        if (v.hp < v.maxHp * 0.3f) maxFwd *= 0.75f;          // damaged engine
        float acc = VehicleTypes.ACCEL[T];
        if (Math.abs(throttle) > 0.08f) {
            float targetSpd = throttle > 0 ? throttle * maxFwd : throttle * VehicleTypes.MAX_REV[T];
            v.speed += (targetSpd - v.speed) * Math.min(1f, dt * acc * (Math.signum(targetSpd) != Math.signum(v.speed) && Math.abs(v.speed) > 1f ? 1.6f : 1f));
        } else {
            v.speed *= (float) Math.exp(-(water ? 1.2f : 2.8f) * dt);
            if (Math.abs(v.speed) < 0.05f) v.speed = 0f;
        }

        float turnRate = VehicleTypes.TURN[T];
        if (T == VehicleTypes.TANK) {
            // tracked: pivot turns even when stationary
            v.yaw -= v.steer * dt * turnRate * (Math.abs(v.speed) < 0.5f ? 0.9f : 1f) * (v.speed < -0.25f ? -1f : 1f);
        } else if (Math.abs(v.speed) > 0.25f) {
            float turnSign = v.speed >= 0f ? 1f : -1f;
            float speedK = Math.min(1f, Math.abs(v.speed) / 4.5f);
            // high-speed understeer keeps fast cars stable
            float hiK = 1f - Math.min(0.35f, Math.max(0f, (Math.abs(v.speed) - 12f) * 0.03f));
            v.yaw -= v.steer * turnSign * dt * turnRate * speedK * hiK;
        }
        v.wheelSpin += v.speed * dt * 2.4f;
        float leanT = twoW ? clamp(-v.steer * Math.min(1f, Math.abs(v.speed) / 6f) * 0.42f, -0.45f, 0.45f)
                : (water ? clamp(-v.steer * Math.min(1f, Math.abs(v.speed) / 8f) * 0.18f, -0.2f, 0.2f) : 0f);
        v.lean += (leanT - v.lean) * Math.min(1f, dt * 6f);

        float fx = (float) Math.sin(v.yaw), fz = (float) Math.cos(v.yaw);
        float nx = v.x + fx * v.speed * dt;
        float nz = v.z + fz * v.speed * dt;
        if (water) {
            // boats stay on water: shallow beach stops them
            boolean nOk = map.terrain == null || map.terrain.height(nx, nz) < SWIM_Y - 0.35f;
            if (nOk && !vehicleBlocked(v, nx, nz)) { v.x = nx; v.z = nz; }
            else v.speed *= -0.2f;
            v.bob += dt;
            float wy = SWIM_Y + 0.05f + (float) Math.sin(v.bob * 1.7f) * 0.06f;
            v.y += (wy - v.y) * Math.min(1f, dt * 6f);
            float tp = -Math.min(0.14f, Math.abs(v.speed) * 0.008f) * Math.signum(v.speed) + (float) Math.sin(v.bob * 1.3f) * 0.02f;
            v.pitch += (tp - v.pitch) * Math.min(1f, dt * 4f);
            v.roll = v.lean;
            if (Math.abs(v.speed) > 4f && rng.nextFloat() < dt * 25f)
                spawnBurst(v.x - fx * VehicleTypes.HALF_L[T], v.y + 0.2f, v.z - fz * VehicleTypes.HALF_L[T], 2, 0.85f, 0.92f, 1f);
        } else {
            if (!vehicleBlocked(v, nx, v.z)) v.x = nx;
            else { if (Math.abs(v.speed) > 7f) crashFx(v); v.speed *= -0.25f; }
            if (!vehicleBlocked(v, v.x, nz)) v.z = nz;
            else { if (Math.abs(v.speed) > 7f) crashFx(v); v.speed *= -0.25f; }
            float gyv = vehGroundY(v.x, v.z, v.y);
            v.y += (gyv - v.y) * Math.min(1f, dt * 12f);
            if (map.terrain != null) {
                float hl = Math.min(2.4f, VehicleTypes.HALF_L[T] * 0.75f), hw = Math.min(1.1f, VehicleTypes.HALF_W[T] * 0.8f);
                float fx2 = fx * hl, fz2 = fz * hl;
                float rx2 = (float) Math.cos(v.yaw) * hw, rz2 = -(float) Math.sin(v.yaw) * hw;
                float tp = (float) Math.atan2(vehGroundY(v.x + fx2, v.z + fz2, v.y) - vehGroundY(v.x - fx2, v.z - fz2, v.y), hl * 2f);
                float tr = (float) Math.atan2(vehGroundY(v.x + rx2, v.z + rz2, v.y) - vehGroundY(v.x - rx2, v.z - rz2, v.y), hw * 2f);
                if (twoW) tr = 0f;
                v.pitch += (tp - v.pitch) * Math.min(1f, dt * 8f);
                v.roll += (tr + v.lean - v.roll) * Math.min(1f, dt * 8f);
                v.speed -= (float) Math.sin(v.pitch) * (T == VehicleTypes.TANK ? 3f : 6f) * dt * Math.signum(v.speed == 0f ? 1f : v.speed);
                if (inWater(v.x, v.z) && v.y < SWIM_Y + 0.6f) {      // v10.1: not while driving over a bridge
                    v.speed *= (float) Math.exp(-3f * dt);
                    if (T != VehicleTypes.TANK && v.y < SWIM_Y + 0.05f) v.hp -= 25f * dt;  // engine flooding
                }
            }
        }

        // Tank cannon (FIRE while driving)
        if (v.cannonCd > 0f) v.cannonCd -= dt;
        if (VehicleTypes.hasCannon(T) && fireHeld && v.cannonCd <= 0f) fireTankCannon(v);
        // Siren / horn flashes handled by renderer via clock

        // Keep player seated & align camera behind vehicle
        posX = v.x;
        posY = v.y + 0.45f;
        bodyYaw = v.yaw;
        posZ = v.z;
        if (Math.abs(v.speed) > 1.2f) {
            float dYaw = wrapAngle(v.yaw - yaw);
            yaw += dYaw * Math.min(1f, dt * 3.2f);
        }

        if (v.hp < v.maxHp * 0.25f) v.burn += dt;
        if (v.hp <= 0f) { destroyVehicle(v, true); return; }

        // Roadkill impact against enemies & monsters
        if (Math.abs(v.speed) > 4.2f) {
            float hit = VehicleTypes.HALF_L[T] * 0.6f + 1.0f;
            float dmg = T == VehicleTypes.CYCLE ? 35f : (T == VehicleTypes.TANK || T == VehicleTypes.BUS || T == VehicleTypes.TRUCK ? 400f : 160f);
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                if (!e.alive || Math.abs(e.y - v.y) > 1.6f) continue;
                float dx = e.x - v.x, dz = e.z - v.z;
                if (dx * dx + dz * dz < hit * hit) {
                    damageEnemy(e, dmg, false, "ROADKILL");
                    screenShake = 0.45f;
                    sound.playHit();
                }
            }
            if (rakshas != null) rakshas.vehicleHit(v, hit, dt);
        }
    }

    /** OBB-ish swept test: circles along the vehicle's length. */
    private boolean vehicleBlocked(Vehicle v, float x, float z) {
        int T = v.type;
        float hw = VehicleTypes.HALF_W[T] * 0.85f, hl = VehicleTypes.HALF_L[T] * 0.9f;
        float fx = (float) Math.sin(v.yaw), fz = (float) Math.cos(v.yaw);
        int n = Math.max(1, (int) Math.ceil(hl / Math.max(0.5f, hw)));
        for (int k = -n; k <= n; k++) {
            float o = hl * k / (float) n * (n == 0 ? 0f : 1f);
            if (collidesVehicle(x + fx * o, z + fz * o, hw)) return true;
            if (map.bridges != null) {                    // v10.1: bridge parapets; boats cannot pass under low decks
                float px = x + fx * o, pz = z + fz * o;
                if (map.bridges.railHit(px, v.y, pz, hw, 1.6f)) return true;
                if (T == VehicleTypes.BOAT) {
                    float d = map.bridges.deckY(px, pz);
                    if (!Float.isNaN(d) && d - 1.1f < v.y + 1.7f) return true;
                }
            }
        }
        // other vehicles
        for (int i = 0; i < vehicles.size(); i++) {
            Vehicle o = vehicles.get(i);
            if (o == v) continue;
            float dx = o.x - x, dz = o.z - z;
            float rr = VehicleTypes.HALF_L[o.type] + hl;
            if (dx * dx + dz * dz > rr * rr) continue;
            float c = (float) Math.cos(o.yaw), sn = (float) Math.sin(o.yaw);
            for (int k = -n; k <= n; k++) {
                float o2 = hl * k / (float) n;
                float px = x + fx * o2 - o.x, pz = z + fz * o2 - o.z;
                float lx = px * c - pz * sn, lz = px * sn + pz * c;
                if (Math.abs(lx) < VehicleTypes.HALF_W[o.type] + hw * 0.8f && Math.abs(lz) < VehicleTypes.HALF_L[o.type] + hw * 0.8f) {
                    if (Math.abs(v.speed) > 6f) o.hp -= Math.abs(v.speed) * 6f;
                    return true;
                }
            }
        }
        return false;
    }

    private void crashFx(Vehicle v) {
        screenShake = Math.min(0.6f, 0.2f + Math.abs(v.speed) * 0.02f);
        v.hp -= Math.abs(v.speed) * 3.5f;
        spawnBurst(v.x + (float) Math.sin(v.yaw) * VehicleTypes.HALF_L[v.type], v.y + 0.8f, v.z + (float) Math.cos(v.yaw) * VehicleTypes.HALF_L[v.type], 10, 1f, 0.85f, 0.5f);
        sound.playHit();
    }

    private void fireTankCannon(Vehicle v) {
        v.cannonCd = 2.4f;
        // aim along camera yaw / pitch (turret follows the camera)
        float cp = (float) Math.cos(pitch);
        float dx = (float) Math.sin(yaw) * cp, dy = (float) Math.sin(pitch) + 0.02f, dz = (float) Math.cos(yaw) * cp;
        float ox = v.x + dx * 4.6f, oy = v.y + 2.2f, oz = v.z + dz * 4.6f;
        float t = raycastWorld3D(ox, oy, oz, dx, dy, dz, 260f, null);
        // also stop at the first enemy along the ray
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            if (!e.alive) continue;
            float ex = e.x - ox, ey = e.y + 1f - oy, ez = e.z - oz;
            float along = ex * dx + ey * dy + ez * dz;
            if (along < 0f || along > t) continue;
            float px = ex - dx * along, py = ey - dy * along, pz = ez - dz * along;
            if (px * px + py * py + pz * pz < 1.4f * 1.4f) t = along;
        }
        float hx = ox + dx * t, hy = oy + dy * t, hz = oz + dz * t;
        Tracer tr = new Tracer();
        tr.x0 = ox; tr.y0 = oy; tr.z0 = oz; tr.x1 = hx; tr.y1 = hy; tr.z1 = hz;
        tr.life = 0.22f; tr.maxLife = 0.22f; tr.r = 1f; tr.g = 0.72f; tr.b = 0.3f;
        tracers.add(tr);
        muzzleTimer = 0.12f;
        screenShake = 0.55f;
        spawnBurst(ox, oy, oz, 14, 1f, 0.75f, 0.3f);
        explodeAt(hx, hy, hz, 7.5f, 220f, "TANK CANNON", true);
    }

    /** Shared blast: damages bots, the player, vehicles, Rakshas & shield walls; FX + sound. */
    public void explodeAt(float x, float y, float z, float radius, float maxDmg, String src, boolean byPlayer) {
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            if (!e.alive) continue;
            float dx = e.x - x, dy = e.y + 0.9f - y, dz = e.z - z;
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < radius) damageEnemy(e, maxDmg * (1f - d / radius * 0.75f), false, src);
        }
        {
            float dx = posX - x, dy = posY + 0.9f - y, dz = posZ - z;
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < radius && !(byPlayer && drivingVehicle != null && VehicleTypes.hasCannon(drivingVehicle.type))) {
                lastHitBy = src;
                applyPlayerDamage(Math.round(maxDmg * 0.55f * (1f - d / radius)), false);
            }
            screenShake = Math.min(0.8f, screenShake + Math.max(0f, 0.6f - d / 120f));
            if (sound != null) sound.playExplosion(d);
        }
        for (int i = vehicles.size() - 1; i >= 0; i--) {
            Vehicle v = vehicles.get(i);
            if (v == drivingVehicle) continue;
            float dx = v.x - x, dz = v.z - z;
            float d = (float) Math.sqrt(dx * dx + dz * dz);
            if (d < radius + 2f) { v.hp -= maxDmg * 1.6f * (1f - d / (radius + 2f)); if (v.hp <= 0f) destroyVehicle(v, false); }
        }
        for (int i = 0; i < glooWalls.size(); i++) {
            GlooWall gw = glooWalls.get(i);
            float dx = gw.x - x, dz = gw.z - z;
            if (dx * dx + dz * dz < radius * radius) { gw.hp -= maxDmg; gw.hitFlash = 0.2f; }
        }
        if (rakshas != null) rakshas.blast(x, y, z, radius, maxDmg, byPlayer);
        spawnExplosionFx(x, y, z, radius);
    }

    public void spawnExplosionFx(float x, float y, float z, float radius) {
        int n = particles.size() > 600 ? 10 : 34;
        for (int i = 0; i < n; i++) {
            Particle pt = new Particle();
            pt.x = x; pt.y = y + 0.3f; pt.z = z;
            float a = rng.nextFloat() * 6.283f, sp = 2f + rng.nextFloat() * radius * 1.4f;
            pt.vx = (float) Math.cos(a) * sp; pt.vz = (float) Math.sin(a) * sp;
            pt.vy = 2f + rng.nextFloat() * radius * 1.2f;
            pt.maxLife = 0.45f + rng.nextFloat() * 0.6f; pt.life = pt.maxLife;
            pt.size = 0.18f + rng.nextFloat() * 0.35f;
            boolean fire = i % 3 != 0;
            pt.r = fire ? 1f : 0.25f; pt.g = fire ? 0.45f + rng.nextFloat() * 0.35f : 0.24f; pt.b = fire ? 0.08f : 0.23f;
            particles.add(pt);
        }
        blasts.add(new float[]{x, y, z, radius, 0f});
    }

    /** v7: short-lived fireball shells rendered by GameView {x, y, z, radius, age}. */
    public final List<float[]> blasts = new ArrayList<float[]>();

    public void destroyVehicle(Vehicle v, boolean withDriver) {
        if (v.wrecked) return;
        v.wrecked = true;
        v.hp = 0f;
        v.speed = 0f;
        spawnExplosionFx(v.x, v.y + 1f, v.z, 5f);
        if (sound != null) sound.playExplosion((float) Math.hypot(posX - v.x, posZ - v.z));
        if (v == drivingVehicle) {
            drivingVehicle = null;
            float rx = (float) Math.cos(v.yaw), rz = -(float) Math.sin(v.yaw);
            posX = v.x - rx * (VehicleTypes.HALF_W[v.type] + 0.8f);
            posZ = v.z - rz * (VehicleTypes.HALF_W[v.type] + 0.8f);
            posY = computeSupportY(posX, v.y + 0.5f, posZ, true);
            if (withDriver) { lastHitBy = "VEHICLE EXPLOSION"; applyPlayerDamage(30, false); }
            showBanner(VehicleTypes.NAME[v.type] + " DESTROYED!");
        }
    }

    // ================================================================ 3D COLLISION & MULTI-FLOOR SUPPORT
    // v6 broadphase scratch (GameState lock held by every caller)
    private final int[] qWall = new int[512], qSlab = new int[256], qStair = new int[64], qProp = new int[128];

    /** Ground height: terrain on the island (water surface acts as a swim floor), y=0 on arena maps. */
    public float groundY(float x, float z) {
        if (map.terrain == null) return 0f;
        return Math.max(map.terrain.height(x, z), SWIM_Y);
    }
    public static final float SWIM_Y = -1.15f;

    public boolean inWater(float x, float z) {
        return map.terrain != null && map.terrain.height(x, z) < SWIM_Y + 0.05f;
    }

    /** v10.1: terrain or bridge deck under a vehicle at height vy. */
    public float vehGroundY(float x, float z, float vy) {
        float g = groundY(x, z);
        if (map.bridges != null) {
            float d = map.bridges.supportY(x, z, vy, 1.4f);
            if (!Float.isNaN(d) && d > g) g = d;
        }
        if (map.railway != null) {                       // v10.2 viaduct deck / platforms
            float d = map.railway.supportY(x, z, vy, 1.4f);
            if (!Float.isNaN(d) && d > g) g = d;
        }
        return g;
    }

    public float computeSupportY(float x, float curY, float z, boolean allowGlooTop) {
        float bestY = groundY(x, z);
        if (map.bridges != null) {                       // v10.1 bridge decks
            float d = map.bridges.supportY(x, z, curY, 0.62f);
            if (!Float.isNaN(d) && d > bestY) bestY = d;
        }
        if (map.railway != null) {                       // v10.2 viaduct deck / station platforms
            float d = map.railway.supportY(x, z, curY, 0.62f);
            if (!Float.isNaN(d) && d > bestY) bestY = d;
        }
        SpatialGrid g = map.grid;
        int nSt = g != null ? g.query(SpatialGrid.CAT_STAIR, x - 0.3f, z - 0.3f, x + 0.3f, z + 0.3f, qStair) : map.stairs.size();
        int nSl = g != null ? g.query(SpatialGrid.CAT_SLAB, x, z, x, z, qSlab) : map.slabs.size();
        // 1. Climbable 3D Staircases!
        for (int q = 0; q < nSt; q++) {
            int i = g != null ? qStair[q] : q;
            Level.StairRamp st = map.stairs.get(i);
            if (x >= st.x0 - 0.15f && x <= st.x1 + 0.15f && z >= st.z0 - 0.20f && z <= st.z1 + 0.20f) {
                float ry = st.heightAt(x, z);
                if (curY >= ry - 0.85f && ry > bestY) {
                    bestY = ry;
                }
            }
        }
        // 2. 2nd-Floor Decks, Balconies & Walkable Rooftops!
        for (int q = 0; q < nSl; q++) {
            Level.FloorSlab sl = map.slabs.get(g != null ? qSlab[q] : q);
            if (x >= sl.x0 && x <= sl.x1 && z >= sl.z0 && z <= sl.z1) {
                if (curY >= sl.yTop - 0.62f && sl.yTop > bestY) {
                    bestY = sl.yTop;
                }
            }
        }
        // v9: boulders are walkable (climb low rock slopes, stand on big rocks)
        int nPr = (g != null && map.big != null) ? g.query(SpatialGrid.CAT_PROP, x - 0.05f, z - 0.05f, x + 0.05f, z + 0.05f, qProp) : 0;
        for (int q = 0; q < nPr; q++) {
            Level.EnvProp pr = map.props.get(qProp[q]);
            if (pr.type != 1 || pr.scale <= 0f) continue;
            float top = rockTopAt(pr, x, z);
            if (top > bestY && curY >= top - 0.62f) bestY = top;
        }
        // 3. Deployed Gloo Wall crystal crest (jump onto Gloo Wall -> roof trick!)
        if (allowGlooTop) {
            for (int i = 0; i < glooWalls.size(); i++) {
                GlooWall gw = glooWalls.get(i);
                if (gw.deployScale > 0.95f && pointInGlooFootprint(x, z, gw, 0.10f) && curY >= gw.y + SHIELD_H - 0.62f) {
                    bestY = Math.max(bestY, gw.y + SHIELD_H);
                }
            }
        }
        return bestY;
    }

    private boolean hitsCeilingSlab(float x, float headY, float z) {
        SpatialGrid g = map.grid;
        int n = g != null ? g.query(SpatialGrid.CAT_SLAB, x, z, x, z, qSlab) : map.slabs.size();
        for (int q = 0; q < n; q++) {
            Level.FloorSlab sl = map.slabs.get(g != null ? qSlab[q] : q);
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
        if (map.bridges != null && map.bridges.railHit(x, y, z, r, h)) return true;   // v10.1 parapets
        if (map.railway != null && map.railway.solidHit(x, y, z, r, h)) return true;  // v10.2 platform walls / stopped train

        SpatialGrid g = map.grid;
        // 1. Building WallBoxes (respects real doorways & upper/lower floors!)
        int nW = g != null ? g.query(SpatialGrid.CAT_WALL, x - r, z - r, x + r, z + r, qWall) : map.walls.size();
        for (int q = 0; q < nW; q++) {
            Level.WallBox wb = map.walls.get(g != null ? qWall[q] : q);
            if (yHead <= wb.y0 + 0.05f || yFoot >= wb.y1 - 0.05f) continue;
            if (x + r > wb.x0 && x - r < wb.x1 && z + r > wb.z0 && z - r < wb.z1) {
                return true;
            }
        }
        // 2. Outdoor Trees, Boulders, Crates & Barrels (near their base)
        float gy = groundY(x, z);
        if (y < gy + 1.8f) {
            int nP = g != null ? g.query(SpatialGrid.CAT_PROP, x - r, z - r, x + r, z + r, qProp) : map.props.size();
            for (int q = 0; q < nP; q++) {
                Level.EnvProp pr = map.props.get(g != null ? qProp[q] : q);
                float dx = x - pr.x, dz = z - pr.z;
                float rr = r + pr.radius;
                float d2 = dx * dx + dz * dz;
                if (d2 >= rr * rr) continue;
                if (pr.type == 1 && pr.scale > 0f && map.big != null) {
                    // v9 boulder: blocked only where its surface rises above a step at our leading edge
                    float d = (float) Math.sqrt(d2), inner = Math.max(0f, d - r);
                    float ix = d > 1e-4f ? pr.x + dx / d * inner : pr.x, iz = d > 1e-4f ? pr.z + dz / d * inner : pr.z;
                    float top = rockTopAt(pr, ix, iz);
                    if (top < -1e8f) top = pr.y + pr.scale * 0.25f;
                    if (y + 0.45f >= top) continue;
                    return true;
                }
                if (y > pr.y + 2.2f) continue;
                return true;
            }
        }
        // 3. Parked Vehicles (solid cover!)
        {
            for (int i = 0; i < vehicles.size(); i++) {
                Vehicle v = vehicles.get(i);
                if (v == drivingVehicle || y > v.y + VehicleTypes.HEIGHT[v.type] - 0.2f || yHead < v.y) continue;
                float dx = x - v.x, dz = z - v.z;
                float hl = VehicleTypes.HALF_L[v.type];
                if (dx * dx + dz * dz > (hl + r + 0.5f) * (hl + r + 0.5f)) continue;
                float c = (float) Math.cos(v.yaw), sn = (float) Math.sin(v.yaw);
                float lx = dx * c - dz * sn, lz = dx * sn + dz * c;
                if (Math.abs(lx) < VehicleTypes.HALF_W[v.type] * 0.92f + r && Math.abs(lz) < hl * 0.95f + r) return true;
            }
        }
        // 4. Active Gloo Wall Shields (unless standing ON TOP of the Gloo Wall!)
        for (int i = 0; i < glooWalls.size(); i++) {
            GlooWall gw = glooWalls.get(i);
            if (y >= gw.y + SHIELD_H * gw.deployScale - 0.1f || yHead <= gw.y) continue;
            if (pointInGlooFootprint(x, z, gw, r)) return true;
        }
        // 5. Prevent enemy stacking (local bots only - 100-player matches use the BR director's buckets)
        if (self != null && enemies.size() <= 40) {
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
        SpatialGrid g = map.grid;
        float gy = groundY(x, z);
        int nW = g != null ? g.query(SpatialGrid.CAT_WALL, x - r, z - r, x + r, z + r, qWall) : map.walls.size();
        for (int q = 0; q < nW; q++) {
            Level.WallBox wb = map.walls.get(g != null ? qWall[q] : q);
            if (wb.y1 < gy + 0.3f || wb.y0 > gy + 2.0f) continue;
            if (x + r > wb.x0 && x - r < wb.x1 && z + r > wb.z0 && z - r < wb.z1) return true;
        }
        int nP = g != null ? g.query(SpatialGrid.CAT_PROP, x - r, z - r, x + r, z + r, qProp) : map.props.size();
        for (int q = 0; q < nP; q++) {
            Level.EnvProp pr = map.props.get(g != null ? qProp[q] : q);
            float dx = x - pr.x, dz = z - pr.z;
            if (dx * dx + dz * dz < (r + pr.radius) * (r + pr.radius)) return true;
        }
        for (int i = 0; i < glooWalls.size(); i++) {
            if (pointInGlooFootprint(x, z, glooWalls.get(i), r)) return true;
        }
        return false;
    }

    public static final float SHIELD_HW = 1.5f, SHIELD_HT = 0.375f, SHIELD_H = 2.25f;

    private boolean pointInGlooFootprint(float x, float z, GlooWall gw, float pad) {
        float dx = x - gw.x, dz = z - gw.z;
        float c = (float) Math.cos(-gw.yaw), s = (float) Math.sin(-gw.yaw);
        float lx = dx * c - dz * s;
        float lz = dx * s + dz * c;
        return Math.abs(lx) < (SHIELD_HW + pad) && Math.abs(lz) < (SHIELD_HT + pad);
    }

    // ================================================================ 3D RAYCASTING & WEAPON COMBAT
    /** Returns distance along unit ray (ox,oy,oz)+t*(dx,dy,dz) to nearest solid world WallBox/Slab/GlooWall! */
    public float raycastWorld3D(float ox, float oy, float oz, float dx, float dy, float dz, float maxDist, GlooWall[] hitGlooOut) {
        float bestT = maxDist;

        if (map.grid != null) {
            bestT = raycastGrid(ox, oy, oz, dx, dy, dz, bestT);
            if (map.terrain != null) {
                float tt = map.terrain.raycast(ox, oy, oz, dx, dy, dz, bestT);
                if (tt >= 0f && tt < bestT) bestT = tt;
            }
        } else {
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
        }
        // Check Gloo Wall Shield ray block!
        for (int i = 0; i < glooWalls.size(); i++) {
            GlooWall gw = glooWalls.get(i);
            float tx = ox - gw.x, tz = oz - gw.z;
            float c = (float) Math.cos(-gw.yaw), s = (float) Math.sin(-gw.yaw);
            float lox = tx * c - tz * s, loz = tx * s + tz * c;
            float ldx = dx * c - dz * s, ldz = dx * s + dz * c;
            float t = rayAABB(lox, oy, loz, ldx, dy, ldz, -SHIELD_HW, gw.y - 0.2f, -SHIELD_HT, SHIELD_HW, gw.y + SHIELD_H * gw.deployScale, SHIELD_HT, bestT);
            if (t >= 0f && t < bestT) {
                bestT = t;
                if (hitGlooOut != null) hitGlooOut[0] = gw;
            }
        }
        return bestT;
    }

    /** 2D DDA through the broadphase grid; tests walls, slabs and tree trunks cell by cell, early-out on hit. */
    private float raycastGrid(float ox, float oy, float oz, float dx, float dy, float dz, float maxT) {
        SpatialGrid g = map.grid;
        float cs = g.cell;
        int cx = (int) Math.floor(ox / cs), cz = (int) Math.floor(oz / cs);
        int stepX = dx > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
        float tDX = Math.abs(dx) > 1e-6f ? Math.abs(cs / dx) : 1e30f;
        float tDZ = Math.abs(dz) > 1e-6f ? Math.abs(cs / dz) : 1e30f;
        float tMX = Math.abs(dx) > 1e-6f ? ((dx > 0 ? (cx + 1) * cs - ox : ox - cx * cs) / Math.abs(dx)) : 1e30f;
        float tMZ = Math.abs(dz) > 1e-6f ? ((dz > 0 ? (cz + 1) * cs - oz : oz - cz * cs) / Math.abs(dz)) : 1e30f;
        int sW = g.beginStamp(SpatialGrid.CAT_WALL), sS = g.beginStamp(SpatialGrid.CAT_SLAB), sP = g.beginStamp(SpatialGrid.CAT_PROP);
        float best = maxT, tCell = 0f;
        for (int guard = 0; guard < 2048 && tCell <= best; guard++) {
            int n = g.cellItems(SpatialGrid.CAT_WALL, cx, cz, sW, qWall);
            for (int q = 0; q < n; q++) {
                Level.WallBox wb = map.walls.get(qWall[q]);
                float t = rayAABB(ox, oy, oz, dx, dy, dz, wb.x0, wb.y0, wb.z0, wb.x1, wb.y1, wb.z1, best);
                if (t >= 0f && t < best) best = t;
            }
            n = g.cellItems(SpatialGrid.CAT_SLAB, cx, cz, sS, qSlab);
            for (int q = 0; q < n; q++) {
                Level.FloorSlab sl = map.slabs.get(qSlab[q]);
                float t = rayAABB(ox, oy, oz, dx, dy, dz, sl.x0, sl.yTop - sl.thickness, sl.z0, sl.x1, sl.yTop, sl.z1, best);
                if (t >= 0f && t < best) best = t;
            }
            n = g.cellItems(SpatialGrid.CAT_PROP, cx, cz, sP, qProp);
            for (int q = 0; q < n; q++) {
                Level.EnvProp pr = map.props.get(qProp[q]);
                float rr = pr.radius * (pr.type == 0 ? 0.8f : 1f);
                float hTop = pr.type == 0 ? pr.y + 5.5f * pr.scale : pr.y + rr * 1.3f;
                float t = rayAABB(ox, oy, oz, dx, dy, dz, pr.x - rr, pr.y - 1f, pr.z - rr, pr.x + rr, hTop, pr.z + rr, best);
                if (t >= 0f && t < best) best = t;
            }
            if (tMX < tMZ) { tCell = tMX; tMX += tDX; cx += stepX; }
            else { tCell = tMZ; tMZ += tDZ; cz += stepZ; }
            if (cx < -1 || cz < -1 || cx > g.n || cz > g.n) break;
        }
        return best;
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
        if (t < dist - 0.12f) return false;
        // v7: smoke grenades block sight
        for (int i = 0; i < smokes.size(); i++) {
            SmokeCloud c = smokes.get(i);
            float k = Math.min(1f, c.life / 2f) * Math.min(1f, (c.maxLife - c.life) / 1.5f);
            float r = c.radius * k;
            if (r < 0.5f) continue;
            float cx = c.x - x0, cy = c.y + 1.2f - y0, cz = c.z - z0;
            float along = (cx * dx + cy * dy + cz * dz) / dist;
            if (along < 0f || along > dist) continue;
            float px = cx - dx / dist * along, py = cy - dy / dist * along, pz = cz - dz / dist * along;
            if (px * px + py * py + pz * pz < r * r) return false;
        }
        return true;
    }

    private void tryFirePlayerWeapon() {
        if (fireTimer <= 0f && !reloading && magAmmo[currentWeapon] > 0) lastShotTimer = 0f;
        if (fireTimer > 0f || reloading) return;
        int w = currentWeapon;
        if (magAmmo[w] <= 0) {
            reload();
            return;
        }

        magAmmo[w]--;
        fireTimer = FIRE_CD[w] * (skillOn(Heroes.SK_RAPID) ? 0.62f : 1f);
        muzzleTimer = 0.065f;
        weaponRecoil = (w == W_AWM) ? 1.0f : (w == W_SHOTGUN ? 0.85f : 0.42f);
        screenShake = Math.min(0.45f, screenShake + (w == W_AWM ? 0.22f : (w == W_SHOTGUN ? 0.16f : 0.05f)));
        sound.playGunshot(w);
        lastShotTimer = 0f;

        int pellets = (w == W_SHOTGUN) ? 8 : 1;
        float spread = (scoped ? SPREAD_ADS[w] : SPREAD_HIP[w]) * (1f - crouchBlend * 0.32f) * (skillOn(Heroes.SK_HITMAN) ? 0.05f : 1f);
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
                if (!e.alive || e.friendly) continue;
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

            Rakshas.Mon hitMon = null;
            boolean monHead = false;
            if (rakshas != null && rakshas.active()) {
                float[] rt = new float[2];
                hitMon = rakshas.rayHit(posX, eyeY, posZ, dx, dy, dz, bestT, rt);
                if (hitMon != null) { bestT = rt[0]; bestE = null; monHead = rt[1] > 0.5f; }
            }
            float endX = posX + dx * bestT;
            float endY = eyeY + dy * bestT;
            float endZ = posZ + dz * bestT;
            if (hitMon != null) {
                rakshas.damage(hitMon, baseDmg * (monHead ? 1.6f : 1f), true);
                anyHit = true; if (monHead) anyHead = true;
                spawnBurst(endX, endY, endZ, 6, 0.55f, 0.1f, 0.6f);
            }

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
                float dmg = (bestHead ? baseDmg * 2.15f : baseDmg) * skillDmgOut(bestHead);
                if (bestE.botIronT > 0f) dmg *= 0.6f;
                if (skillOn(Heroes.SK_LIFESTEAL) && bestE.alive) hp = Math.min(maxHp, hp + Math.max(1, Math.round(Math.min(dmg, bestE.hp) * 0.3f)));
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
        if (!e.alive || e.friendly) return;
        damageDealt += Math.round(Math.min(dmg, Math.max(0f, e.hp)));
        if (e.remote || e.netBot) {
            // owner applies the damage; we only show feedback
            lan.sendHit(e, dmg, headshot);
            e.hurtFlash = 0.15f;
            if (dmgPopups.size() < 24) dmgPopups.add(new float[]{e.x, e.visualY + (headshot ? 1.95f : 1.55f), e.z, Math.round(dmg), 0.9f, headshot ? 1f : 0f});
            return;
        }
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
                glooCount = Math.min(GLOO_CAP, glooCount + 1);
            }
            addCoins(headshot ? 60 : 40, null);
            showKillFeed((headshot ? "HEADSHOT!  " : "KNOCKED  ") + src + "  (+" + pts + ")");
            spawnBurst(e.x, e.visualY + 1.0f, e.z, 14, 1.0f, 0.55f, 0.20f);

            if (gameMode == Level.MODE_CLASSIC_BR && br != null) {
                br.killBot(e, null, src);
                br.feed.get(0).text = "YOU  [" + WEAPON_NAMES[currentWeapon] + (headshot ? " \u2022 HS" : "") + "]  " + e.name;
                br.feed.get(0).player = true;
                e.deathTimer = 0.80f;
            } else if (gameMode == Level.MODE_TRAINING) {
                e.deathTimer = 2.5f;
            }
            if (lanMatch) lan.sendKill(playerName, e.name, WEAPON_NAMES[currentWeapon], lan.myTeam, false);
            if (lanMatch && gameMode == Level.MODE_CLASH_TDM) {
                toSpawnInWave++;
            } else if (gameMode == Level.MODE_CLASH_TDM) {
                if (kills >= tdmTargetKills) {
                    triggerBravoWin();
                } else {
                    toSpawnInWave++; // respawn enemy fighter to keep 4v4 action continuous!
                }
            }
        }
    }

    public void triggerBravoWin() {
        if (screen != SCREEN_PLAYING) return;
        finalRank = 1;
        screen = SCREEN_VICTORY;
        fireHeld = false;
        moveJoyX = 0f; moveJoyY = 0f;
        score += 500;
        if (score > highScore) {
            highScore = score;
            prefs.edit().putInt("high_score", highScore).apply();
        }
        awardGold(true);
        sound.playVictory();
    }

    // ================================================================ MODE LOGIC, SAFE ZONE & AI
    private void updateModeAndSpawning(float dt) {
        if (br != null) { br.update(dt); return; }
        if (lanMatch && !lan.isHost) return;          // bots come from the host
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
        } else if (gameMode == Level.MODE_TRAINING) {
            if (enemies.size() < map.spawns.size()) {
                for (int i = 0; i < map.spawns.size(); i++) {
                    float[] sp = map.spawns.get(i);
                    boolean taken = false;
                    for (int k = 0; k < enemies.size(); k++) {
                        Enemy o = enemies.get(k);
                        if (Math.abs(o.x - sp[0]) < 0.5f && Math.abs(o.z - sp[2]) < 0.5f) { taken = true; break; }
                    }
                    if (!taken) spawnDummy(sp);
                }
            }
            for (int w = 0; w < 5; w++) if (owned[w]) reserveAmmo[w] = 999;
            hp = Math.min(maxHp, hp + 1);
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

    private void spawnDummy(float[] sp) {
        Enemy e = new Enemy();
        e.dummy = true;
        e.name = "TARGET";
        e.x = sp[0]; e.y = sp[1]; e.z = sp[2]; e.visualY = e.y;
        e.type = 1; e.weaponType = W_SCAR;
        e.maxHp = 200f; e.hp = e.maxHp;
        e.yaw = (float) Math.PI;
        e.engaged = false;
        enemies.add(e);
    }

    private void spawnEnemy() {
        spawnEnemyInner();
        if (!enemies.isEmpty()) {
            Enemy ne = enemies.get(enemies.size() - 1);
            if (ne.netId == 0 && !ne.remote) ne.netId = nextBotNetId++;
        }
    }

    private void spawnEnemyInner() {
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

    private int aiFrame = 0;

    private void updateEnemies(float dtIn) {
        Iterator<Enemy> it = enemies.iterator();
        aiFrame++;
        int aiIdx = 0;
        boolean throttle = map != null && map.big != null && !lanMatch;
        while (it.hasNext()) {
            Enemy e = it.next();
            float dt = dtIn;
            aiIdx++;
            // v7 perf: far-away ground bots think every 4th frame with the accumulated dt
            if (throttle && e.alive && e.airPhase == AIR_NONE) {
                float fdx = posX - e.x, fdz = posZ - e.z;
                if (fdx * fdx + fdz * fdz > 280f * 280f) {
                    e.aiAcc += dtIn;
                    if (((aiFrame + aiIdx) & 3) != 0) continue;
                    dt = Math.min(0.25f, e.aiAcc);
                    e.aiAcc = 0f;
                } else e.aiAcc = 0f;
            }
            if (e.hurtFlash > 0f) e.hurtFlash -= dt;
            if (e.muzzleFlash > 0f) e.muzzleFlash -= dt;
            if (e.recoilKick > 0f) e.recoilKick = Math.max(0f, e.recoilKick - dt * 5f);

            if (!e.alive) {
                e.deathAnim = Math.min(1f, e.deathAnim + dt * 3.8f);
                e.deathTimer -= dt;
                if (e.deathTimer <= 0f) it.remove();
                continue;
            }

            // ---- LAN puppets: smooth interpolation toward the last network state, no AI
            if (e.remote || e.netBot) {
                e.netTimer += dt;
                float k = Math.min(1f, dt * 12f);
                float pdx = e.tx - e.x, pdz = e.tz - e.z;
                if (pdx * pdx + pdz * pdz > 100f) { e.x = e.tx; e.z = e.tz; e.y = e.ty; e.visualY = e.ty; }
                e.x += pdx * k; e.z += pdz * k; e.y += (e.ty - e.y) * k;
                e.visualY += (e.y - e.visualY) * Math.min(1f, dt * 14f);
                e.yaw = wrapAngle(e.yaw + wrapAngle(e.tyaw - e.yaw) * k);
                e.animPhase += dt * (2.2f + e.speedBlend * 4.3f * 1.65f);
                if (e.netTimer > (e.remote ? 10f : 3f)) it.remove();
                continue;
            }
            // ---- target = nearest hostile human (me, or a LAN player when hosting)
            float tgX = posX, tgY = posY, tgZ = posZ, tgEye = getPlayerEyeY();
            int tgAir = airPhase, tgPeer = -1;
            boolean meHostile = (!lanMatch || e.team != lan.myTeam) && !skillOn(Heroes.SK_GHOST);
            float bestD = meHostile && hp > 0 ? (posX - e.x) * (posX - e.x) + (posZ - e.z) * (posZ - e.z) : 1e12f;
            boolean bigMapAi = map.terrain != null;
            // v10: stunned by BIJLI -> frozen, no fire
            if (e.stunT > 0f) { e.stunT -= dt; e.vx *= 0.8f; e.vz *= 0.8f; e.speedBlend *= 0.9f; continue; }
            botSkill(e, dt);
            Enemy tgBot = null; boolean tgDecoy = false;
            if (e.airPhase == AIR_NONE && !e.dummy) {
                e.tgScan += dt * 1.6f;            // rescan ~every 0.6 s
                botPickBotTarget(e, bigMapAi);
                if (e.tgBot != null) {
                    Enemy o = e.tgBot;
                    float d2 = (o.x - e.x) * (o.x - e.x) + (o.z - e.z) * (o.z - e.z);
                    // prefer a bot unless the player is clearly closer (or just hurt us)
                    boolean playerHurtMe = e.hurtFlash > 0f && lastShotTimer < 0.5f;
                    if (d2 < bestD * 0.85f && !playerHurtMe) {
                        bestD = d2; tgX = o.x; tgY = o.y; tgZ = o.z; tgEye = o.visualY + 1.56f - o.crouchBlend * 0.4f;
                        tgAir = AIR_NONE; tgPeer = -2; tgBot = o;
                    }
                }
                if (decoyT > 0f) {
                    float d2 = (decoyX - e.x) * (decoyX - e.x) + (decoyZ - e.z) * (decoyZ - e.z);
                    if (d2 < 50f * 50f) { tgX = decoyX; tgY = decoyY; tgZ = decoyZ; tgEye = decoyY + 1.5f; tgAir = AIR_NONE; tgPeer = -3; tgBot = null; tgDecoy = true; bestD = d2; }
                }
            }
            if (lanMatch && lan.isHost) {
                for (int q = 0; q < lan.peers.size(); q++) {
                    LanSession.Peer pr = lan.peers.get(q);
                    if (!pr.alive || pr.team == e.team) continue;
                    float d2 = (pr.x - e.x) * (pr.x - e.x) + (pr.z - e.z) * (pr.z - e.z);
                    if (d2 < bestD) {
                        bestD = d2; tgX = pr.x; tgY = pr.y; tgZ = pr.z; tgEye = pr.y + 1.56f - pr.crouch * 0.48f;
                        tgAir = pr.air; tgPeer = pr.id;
                    }
                }
            }
            if (bestD >= 1e11f) { e.speedBlend *= 0.9f; continue; }
            float dx = tgX - e.x;
            float dy = (tgY + 1.3f) - (e.y + 1.3f);
            float dz = tgZ - e.z;
            float horizDist = (float) Math.sqrt(dx * dx + dz * dz);
            float dist3D = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (horizDist < 0.001f) horizDist = 0.001f;

            if (e.dummy) { e.visualY = e.y; continue; }
            if (e.airPhase != AIR_NONE) continue;              // airborne bots are driven by the BR director
            boolean bigMap = map.terrain != null;
            if (bigMap && horizDist > 230f) { if (br != null) br.coarseBot(e, dt); continue; }
            float sightR = bigMap ? 115f : 44f;
            boolean los = dist3D < sightR && tgAir == AIR_NONE && hasLineOfSight3D(
                    e.x, e.y + 1.42f - e.crouchBlend * 0.35f, e.z,
                    tgX, tgEye - 0.12f, tgZ);
            if (!bigMap) e.engaged = true;
            else if (los && (dist3D < 70f || e.hurtFlash > 0f || lastShotTimer < 1.5f)) e.engaged = true;
            else if (los && tgBot != null) e.engaged = true;
            else if (e.lastSeen > 14f) e.engaged = false;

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
            float goalX = tgX, goalZ = tgZ;
            if (bigMap && !e.engaged) { goalX = e.roamX; goalZ = e.roamZ; }
            if (gameMode == Level.MODE_CLASSIC_BR) {
                float zdx = e.x - zoneCenterX, zdz = e.z - zoneCenterZ;
                if (zdx * zdx + zdz * zdz > (zoneRadius * 0.92f) * (zoneRadius * 0.92f)) {
                    goalX = zoneCenterX;
                    goalZ = zoneCenterZ;
                }
            }
            // If player is on a different floor (|dy| > 1.8m) and no LOS, route toward nearest staircase!
            if (!bigMap && !los && Math.abs(tgY - e.y) > 1.8f && !map.stairs.isEmpty()) {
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

            if (los && e.engaged) {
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

            // v9: detour after getting wedged; escape overlaps instead of freezing in place
            if (e.detourT > 0f) {
                e.detourT -= dt;
                float ds = Math.max(2.2f, (float) Math.sqrt(wishVx * wishVx + wishVz * wishVz));
                e.vx += ((float) Math.sin(e.detourA) * ds - e.vx) * Math.min(1f, dt * 8.5f);
                e.vz += ((float) Math.cos(e.detourA) * ds - e.vz) * Math.min(1f, dt * 8.5f);
            }
            boolean eOver = collides3D(e.x, e.y, e.z, 0.34f, 1.6f, e);
            float ex0 = e.x, ez0 = e.z;
            float nx = e.x + e.vx * dt;
            if (eOver || !collides3D(nx, e.y, e.z, 0.34f, 1.6f, e)) e.x = nx; else e.vx *= -0.2f;
            float nz = e.z + e.vz * dt;
            if (eOver || !collides3D(e.x, e.y, nz, 0.34f, 1.6f, e)) e.z = nz; else e.vz *= -0.2f;
            if (eOver) {
                e.overT += dt;
                if (e.overT > 0.35f) {
                    e.overT = 0f;
                    if (findFreeSpot(e.x, e.y, e.z, 0.34f, 1.6f, e, 3.0f, freeTmp)) { e.x = freeTmp[0]; e.z = freeTmp[1]; }
                }
            } else e.overT = 0f;
            float wishSp = wishVx * wishVx + wishVz * wishVz;
            if (wishSp > 1.0f && Math.abs(e.x - ex0) + Math.abs(e.z - ez0) < 0.004f) {
                e.stuckT += dt;
                if (e.stuckT > 1.2f) {   // pick a free side direction and walk it for a moment
                    e.stuckT = 0f; e.detourT = 0.9f + rng.nextFloat() * 0.8f;
                    float base = (float) Math.atan2(wishVx, wishVz);
                    e.detourA = base + (rng.nextBoolean() ? 1f : -1f) * (1.2f + rng.nextFloat() * 0.9f);
                }
            } else if (e.stuckT > 0f) e.stuckT = Math.max(0f, e.stuckT - dt);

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
            float targetYaw = (los && e.engaged) ? (float) Math.atan2(dx, dz)
                    : (spd > 0.25f ? (float) Math.atan2(e.vx, e.vz) : (float) Math.atan2(dx, dz));
            e.yaw = wrapAngle(e.yaw + wrapAngle(targetYaw - e.yaw) * Math.min(1f, dt * 9.5f));
            float targetPitch = los ? clamp((float) Math.atan2(dy, horizDist), -0.65f, 0.65f) : 0f;
            e.aimPitch += (targetPitch - e.aimPitch) * Math.min(1f, dt * 8f);

            // Ranged firearm combat - only once engaged and after a human-like reaction delay
            e.attackCd -= dt;
            if (los) { e.lastSeen = 0f; if (e.reaction > 0f) e.reaction -= dt; }
            else { e.lastSeen += dt; if (e.lastSeen > 2.5f) e.reaction = 0.55f + rng.nextFloat() * 0.75f; }
            if (los && e.engaged && e.reaction <= 0f && tgAir == AIR_NONE && e.attackCd <= 0f) {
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
                } else if (tgBot != null || tgDecoy) {
                    tr.x1 = tgX + (rng.nextFloat() - 0.5f) * 0.45f;
                    tr.y1 = tgEye - 0.25f + (rng.nextFloat() - 0.5f) * 0.35f;
                    tr.z1 = tgZ + (rng.nextFloat() - 0.5f) * 0.45f;
                    if (tgBot != null) botShootsBot(e, tgBot, dist3D);
                } else {
                    tr.x1 = tgX + (rng.nextFloat() - 0.5f) * 0.45f;
                    tr.y1 = tgEye - 0.25f + (rng.nextFloat() - 0.5f) * 0.35f;
                    tr.z1 = tgZ + (rng.nextFloat() - 0.5f) * 0.45f;

                    // v6: bots hit far less often and much softer (user request) - movement & cover matter
                    float pSpeed = (float) Math.sqrt(velX * velX + velZ * velZ);
                    float hitProb = clamp(0.34f - dist3D * 0.0085f - (crouching ? 0.08f : 0f) - (proning ? 0.14f : 0f)
                            - (pSpeed > 3.5f ? 0.08f : 0f) - (drivingVehicle != null ? 0.14f : 0f), 0.04f, 0.36f);
                    if (rng.nextFloat() < hitProb * botAccuracyMul) {
                        int rawDmg = (e.type == 3) ? 7 : (e.weaponType == W_SHOTGUN && dist3D < 8f ? 8 : 5);
                        rawDmg = Math.max(1, Math.round(rawDmg * botDamageMul));
                        boolean hs = rng.nextInt(100) < 8;
                        if (tgPeer >= 0) lan.sendBotDamage(tgPeer, rawDmg, hs, e.name);
                        else { lastHitBy = e.name; applyPlayerDamage(rawDmg, hs); }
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
            Vehicle dv = drivingVehicle;
            dv.hp -= rawDmg * 1.4f;
            boolean armored = dv.type == VehicleTypes.TANK || dv.type == VehicleTypes.ARMORED;
            boolean exposed = VehicleTypes.isTwoWheel(dv.type);
            rawDmg = armored ? 0 : (exposed ? rawDmg : Math.max(2, rawDmg / 2));
            if (dv.hp <= 0f) destroyVehicle(dv, false);
            if (rawDmg <= 0) return;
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
        if (buffTimer > 0f && buffType == BUFF_SHIELD) mult *= 0.65f;      // v8: food buff
        if (skillOn(Heroes.SK_IRON)) mult *= 0.5f;                          // v10 hero skills
        else if (skillOn(Heroes.SK_LANGAR)) mult *= 0.8f;
        int finalDmg = Math.max(2, Math.round(rawDmg * mult));
        hp -= finalDmg;
        hurtFlashTimer = 0.28f;
        screenShake = Math.min(0.45f, screenShake + 0.16f);
        sound.playHurt();

        if (hp <= 0 && lanMatch) {
            String killer = lastHitBy.length() > 0 ? lastHitBy : "Enemy";
            lan.sendKill(killer, playerName, "", lastHitTeam, true);
            lastHitTeam = 1;
            if (gameMode == Level.MODE_CLASH_TDM) {
                hp = maxHp;
                posX = map.playerX; posZ = map.playerZ;
                if (lan.myTeam == 1) { posX = map.worldSize - posX; posZ = map.worldSize - posZ; }
                posY = groundY(posX, posZ);
                yaw = map.playerYaw + (lan.myTeam == 1 ? (float) Math.PI : 0f);
                for (int w = 0; w < 5; w++) if (owned[w]) { magAmmo[w] = MAG_SIZE[w]; reserveAmmo[w] = Math.max(reserveAmmo[w], MAG_SIZE[w] * 3); }
                showBanner("ELIMINATED BY " + killer + "  \u2022  RESPAWNED");
            } else {
                onPlayerKilled(killer);
            }
            return;
        }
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
                onPlayerKilled("ENEMY");
            }
        }
    }

    public String deathCause = "";
    public String lastHitBy = "";
    public int finalRank = 0;

    // ================================================================ v6 LAN hooks (called inside the gs lock)
    private int lastHitTeam = 1;

    public synchronized void beginLanMatch(LanSession s) {
        lanMatch = true;
        gameMode = s.mode == Level.MODE_CLASSIC_BR ? Level.MODE_CLASSIC_BR : Level.MODE_CLASH_TDM;
        screen = SCREEN_LOBBY;           // allow requestStart
        requestStart();
    }

    private Enemy findNet(boolean remote, int id) {
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            if (e.netId == id && (remote ? e.remote : !e.remote)) return e;
        }
        return null;
    }

    public void applyRemotePeer(LanSession.Peer p, boolean hostile) {
        if (screen != SCREEN_PLAYING) return;
        Enemy e = findNet(true, p.id);
        if (e == null) {
            if (!p.alive) return;
            e = new Enemy();
            e.remote = true;
            e.netId = p.id;
            e.x = e.tx = p.x; e.y = e.ty = e.visualY = p.y; e.z = e.tz = p.z;
            e.maxHp = 100f;
            e.type = 1;
            enemies.add(e);
        }
        e.name = p.name;
        e.team = p.team;
        e.friendly = !hostile;
        e.tx = p.x; e.ty = p.y; e.tz = p.z; e.tyaw = p.yaw;
        e.aimPitch = p.pitch;
        e.speedBlend = p.speed;
        e.crouchBlend = p.crouch;
        e.weaponType = p.weapon;
        e.hp = p.hp;
        e.airPhase = p.air == AIR_PLANE ? AIR_PLANE : (p.air == AIR_NONE ? AIR_NONE : p.air);
        if (p.firing) { e.muzzleFlash = 0.06f; e.recoilKick = 0.6f; }
        e.netTimer = 0f;
        if (e.alive && !p.alive) { e.alive = false; e.deathAnim = 0.001f; e.deathTimer = 4f; }
        else if (!e.alive && p.alive) { e.alive = true; e.deathAnim = 0f; e.x = p.x; e.z = p.z; e.y = e.visualY = p.y; }
    }

    public void applyRemoteBot(int id, float x, float y, float z, float yaw, float pitch, float spd, float cr,
                               int weapon, int type, int hpv, boolean alive, boolean firing, int air, int team) {
        if (screen != SCREEN_PLAYING) return;
        Enemy e = findNet(false, id);
        if (e == null) {
            if (!alive) return;
            e = new Enemy();
            e.netBot = true;
            e.netId = id;
            e.x = e.tx = x; e.y = e.ty = e.visualY = y; e.z = e.tz = z;
            e.maxHp = type == 3 ? 115f : 100f;
            e.name = "Bot";
            enemies.add(e);
        }
        e.tx = x; e.ty = y; e.tz = z; e.tyaw = yaw;
        e.aimPitch = pitch; e.speedBlend = spd; e.crouchBlend = cr;
        e.weaponType = weapon; e.type = type; e.hp = hpv;
        e.airPhase = air;
        e.team = team;
        e.friendly = team == lan.myTeam;
        if (firing) {
            if (e.muzzleFlash <= 0f && dist2(e.x, e.z, posX, posZ) < 120f * 120f) {
                Tracer tr = new Tracer();
                tr.x0 = e.x + (float) Math.sin(e.yaw) * 0.55f; tr.y0 = e.visualY + 1.34f; tr.z0 = e.z + (float) Math.cos(e.yaw) * 0.55f;
                tr.x1 = tr.x0 + (float) Math.sin(e.yaw) * 30f; tr.y1 = tr.y0; tr.z1 = tr.z0 + (float) Math.cos(e.yaw) * 30f;
                tr.maxLife = 0.07f; tr.life = tr.maxLife; tr.r = 1f; tr.g = 0.4f; tr.b = 0.25f;
                tracers.add(tr);
            }
            e.muzzleFlash = 0.08f; e.recoilKick = 1f;
        }
        e.netTimer = 0f;
        if (e.alive && !alive) { e.alive = false; e.deathAnim = 0.001f; e.deathTimer = 2.5f; }
    }

    private static float dist2(float ax, float az, float bx, float bz) {
        return (ax - bx) * (ax - bx) + (az - bz) * (az - bz);
    }

    public void removeRemotePeer(int id) {
        Enemy e = findNet(true, id);
        if (e != null) enemies.remove(e);
    }

    /** Host: a LAN client shot one of the host bots. */
    public void applyNetHitOnBot(int botId, float dmg, boolean hs, String shooter, int shooterTeam, int shooterId) {
        Enemy e = findNet(false, botId);
        if (e == null || !e.alive || e.remote) return;
        e.hp -= dmg;
        e.hurtFlash = 0.15f;
        e.engaged = true;
        if (e.hp <= 0f) {
            if (br != null) { br.killBot(e, null, shooter); br.feed.get(0).text = shooter + "  [LAN]  " + e.name; }
            else { e.alive = false; e.deathAnim = 0.001f; e.deathTimer = 1.2f; }
            if (gameMode == Level.MODE_CLASH_TDM) toSpawnInWave++;
            lan.sendKill(shooter, e.name, "", shooterTeam, false);
        }
    }

    /** A LAN human shot me. */
    public void applyNetHitOnMe(float dmg, boolean hs, String shooter, int shooterTeam, int wpn) {
        if (screen != SCREEN_PLAYING || shooterTeam == lan.myTeam && gameMode != Level.MODE_CLASH_TDM) return;
        if (shooterTeam == lan.myTeam) return;
        lastHitBy = shooter;
        lastHitTeam = shooterTeam;
        applyPlayerDamage(Math.max(1, Math.round(dmg * 0.55f)), hs);
    }

    /** Host bot hit me (I'm a client). */
    public void applyNetBotDamageOnMe(int dmg, boolean hs, String botName) {
        if (screen != SCREEN_PLAYING) return;
        lastHitBy = botName;
        lastHitTeam = 1;
        applyPlayerDamage(dmg, hs);
    }

    public void addLanFeed(String killer, String victim, String how) {
        boolean mine = killer.equals(playerName);
        if (mine) {
            kills++;
            score += 150;
            showKillFeed("ELIMINATED  " + victim);
            if (sound != null) sound.playKill();
        }
        if (br != null) br.addFeed(killer + "  \u25B8  " + victim, mine);
        else {
            killFeedText = killer + "  \u25B8  " + victim;
            killFeedTimer = 3.5f;
        }
    }

    public void onLanMatchEnd(boolean won) {
        if (screen != SCREEN_PLAYING) return;
        if (won) triggerBravoWin();
        else onPlayerKilled("ENEMY TEAM");
    }

    /** Player eliminated (BR / survival / training): rank + "Oops" end screen. */
    public void onPlayerKilled(String src) {
        if (screen != SCREEN_PLAYING) return;
        hp = 0;
        deathCause = src;
        finalRank = Math.max(2, brAlive);
        screen = SCREEN_GAMEOVER;
        fireHeld = false;
        moveJoyX = 0f; moveJoyY = 0f;
        awardGold(false);
        if (sound != null) sound.playDefeat();
    }

    private void updateGlooWalls(float dt) {
        Iterator<GlooWall> it = glooWalls.iterator();
        while (it.hasNext()) {
            GlooWall gw = it.next();
            // Slow, heavy rise (~1.25 s) with a grinding jolt pattern - it tears up out of the ground
            if (gw.deployScale < 1f) {
                float prev = gw.deployScale;
                float jolt = 0.55f + 0.45f * (float) Math.abs(Math.sin(gw.deployScale * 19f));
                gw.deployScale = Math.min(1f, gw.deployScale + dt * 0.80f * jolt);
                if ((int) (prev * 6f) != (int) (gw.deployScale * 6f)) {
                    float c = (float) Math.cos(gw.yaw), s2 = (float) Math.sin(gw.yaw);
                    float off = (rng.nextFloat() - 0.5f) * 2.6f;
                    spawnBurst(gw.x + c * off, gw.y + 0.1f, gw.z - s2 * off, 6, 0.40f, 0.31f, 0.20f);
                    screenShake = Math.max(screenShake, 0.18f);
                }
            }
            if (gw.hitFlash > 0f) gw.hitFlash -= dt;
            gw.life -= dt;
            if (gw.hp <= 0f || gw.life <= 0f) {
                spawnBurst(gw.x, gw.y + 1.0f, gw.z, 20, 0.45f, 0.42f, 0.40f);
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
                        else if (medkitCount < MED_CAP) { medkitCount++; showBanner("MEDKIT STORED (x" + medkitCount + ")"); }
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
                        if (glooCount < GLOO_CAP) {
                            glooCount = Math.min(GLOO_CAP, glooCount + 2);
                            showBanner("+2 GX SHIELD WALLS!");
                        } else taken = false;
                        break;
                    case Level.PK_COIN:
                        { int gv = p.value > 0 ? p.value : 60, tier = HudView.gemTier(gv);
                          if (tier >= 2) addCoins(gv, tier == 3 ? "\u25C6 DIAMOND GEM" : "\u25C6 GOLD GEM"); else addCoins(gv, null); }
                        break;
                    case Level.PK_FRAG:
                        if (fragCount < FRAG_CAP) { fragCount = Math.min(FRAG_CAP, fragCount + 2); showBanner("+2 FRAG GRENADES"); }
                        else taken = false;
                        break;
                    case Level.PK_SMOKE:
                        if (smokeCount < SMOKE_CAP) { smokeCount = Math.min(SMOKE_CAP, smokeCount + 2); showBanner("+2 SMOKE GRENADES"); }
                        else taken = false;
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

    public void spawnBurst(float x, float y, float z, int count, float r, float g, float b) {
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

    public static float wrapAngle(float a) {
        while (a > Math.PI) a -= (float) (Math.PI * 2.0);
        while (a < -Math.PI) a += (float) (Math.PI * 2.0);
        return a;
    }

    // ================================================================ v7 SYSTEMS
    public void addCoins(int n, String reason) {
        coins += n;
        coinsEarnedTotal += n;
        coinFlash = 1f;
        if (sound != null) sound.playCoin();
        if (reason != null) showBanner(reason + "  +" + n + " GEMS");
        else if (dmgPopups.size() < 24) dmgPopups.add(new float[]{posX, posY + 2.2f, posZ, n, 1.1f, 2f});
    }

    // ================================================================ v10 HEROES & SKILLS
    public boolean ownsHero(int h) { return (ownedHeroes & (1 << h)) != 0; }

    /** Buy (if needed) and select a hero. Returns 1 = selected, 2 = bought+selected, -1 = not enough gold. */
    public synchronized int buyOrSelectHero(int h) {
        if (h < 0 || h >= Heroes.COUNT) return 0;
        int r = 1;
        if (!ownsHero(h)) {
            if (gold < Heroes.COST[h]) return -1;
            gold -= Heroes.COST[h];
            ownedHeroes |= 1 << h;
            r = 2;
        }
        playerHuman = h;
        prefs.edit().putInt("gold", gold).putInt("owned_heroes", ownedHeroes).putInt("hero", h).apply();
        return r;
    }

    public int skillKind() { return Heroes.SK[playerHuman]; }
    public boolean skillOn(int kind) { return skillT > 0f && Heroes.SK[playerHuman] == kind; }
    public boolean skillReady() { return skillCd <= 0f; }

    /** Pick 7 distinct bot heroes (not the player's) for this match. */
    private void rollBotPool() {
        int n = 0; int[] pool = new int[7];
        while (n < 7) {
            int h = rng.nextInt(Heroes.COUNT);
            if (h == playerHuman) continue;
            boolean dup = false;
            for (int k = 0; k < n; k++) if (pool[k] == h) dup = true;
            if (!dup) pool[n++] = h;
        }
        botPool = pool;
    }

    public synchronized void useSkill() {
        if (screen != SCREEN_PLAYING || hp <= 0 || airPhase != AIR_NONE) return;
        if (skillCd > 0f) { showBanner(Heroes.SKILL[playerHuman] + " READY IN " + (int) Math.ceil(skillCd) + "s"); return; }
        int h = playerHuman, k = Heroes.SK[h];
        float fx = (float) Math.sin(yaw), fz = (float) Math.cos(yaw);
        switch (k) {
            case Heroes.SK_HEAL: hp = Math.min(maxHp, hp + 40); break;
            case Heroes.SK_FORT:
                for (int i = -1; i <= 1; i++) spawnSkillWall(posX + fx * 2.7f + fz * i * 2.1f, posZ + fz * 2.7f - fx * i * 2.1f, yaw + (float) Math.PI);
                break;
            case Heroes.SK_RING:
                for (int i = 0; i < 4; i++) {
                    float a = yaw + i * 1.5708f;
                    spawnSkillWall(posX + (float) Math.sin(a) * 2.6f, posZ + (float) Math.cos(a) * 2.6f, a + (float) Math.PI);
                }
                break;
            case Heroes.SK_REPAIR:
                helmetLevel = Math.min(3, helmetLevel + 1); vestLevel = Math.min(3, vestLevel + 1);
                helmetHp = 100f; vestHp = 100f; hp = Math.min(maxHp, hp + 25);
                break;
            case Heroes.SK_RAPID:
                magAmmo[currentWeapon] = MAG_SIZE[currentWeapon]; reloading = false; break;
            case Heroes.SK_SMOKE: {
                SmokeCloud c = new SmokeCloud();
                c.x = posX; c.y = posY; c.z = posZ; c.radius = 7f; c.maxLife = 12f; c.life = c.maxLife;
                smokes.add(c);
                if (sound != null) sound.playSmoke(0f);
                break;
            }
            case Heroes.SK_AIRSTRIKE: {
                float cp = (float) Math.cos(pitch), d = 60f;
                float dirX = fx * cp, dirY = (float) Math.sin(pitch), dirZ = fz * cp;
                float t = raycastWorld3D(posX, getPlayerEyeY(), posZ, dirX, dirY, dirZ, d, null);
                float tx = posX + dirX * Math.min(t, d), tz = posZ + dirZ * Math.min(t, d);
                for (int i = 0; i < 3; i++) {
                    float ox = (rng.nextFloat() - 0.5f) * 7f, oz = (rng.nextFloat() - 0.5f) * 7f;
                    airstrikes.add(new float[]{tx + ox, tz + oz, 1.0f + i * 0.55f});
                }
                showBanner("BRAHMASTRA INCOMING!");
                break;
            }
            case Heroes.SK_LEAP:
                if (onGround || coyoteTimer > 0f) { velY = 15f; onGround = false; coyoteTimer = 0f; crouching = false; proning = false; }
                leapNoFall = true;
                break;
            case Heroes.SK_EMP:
                for (int i = 0; i < enemies.size(); i++) {
                    Enemy e = enemies.get(i);
                    if (!e.alive || e.friendly) continue;
                    float dx = e.x - posX, dz = e.z - posZ;
                    if (dx * dx + dz * dz < 18f * 18f) { e.stunT = 3f; e.hurtFlash = 0.3f; spawnBurst(e.x, e.visualY + 1.6f, e.z, 8, 0.5f, 0.7f, 1f); }
                }
                break;
            case Heroes.SK_DECOY:
                decoyX = posX + fx * 6f; decoyZ = posZ + fz * 6f; decoyY = computeSupportY(decoyX, posY + 1f, decoyZ, false); decoyT = Heroes.DUR[h];
                break;
            case Heroes.SK_SCAN: scanT = Heroes.DUR[h]; break;
        }
        skillT = Heroes.DUR[h];
        skillCd = Heroes.CD[h];
        skillFlash = 1f;
        if (sound != null) sound.uiConfirm();
        spawnBurst(posX, posY + 1.2f, posZ, 16, Heroes.COL[h][0] / 255f, Heroes.COL[h][1] / 255f, Heroes.COL[h][2] / 255f);
        showBanner(Heroes.SKILL[playerHuman] + "!");
    }

    private void spawnSkillWall(float gx, float gz, float wyaw) {
        gx = clamp(gx, 1.5f, map.worldSize - 1.5f);
        gz = clamp(gz, 1.5f, map.worldSize - 1.5f);
        GlooWall gw = new GlooWall();
        gw.x = gx; gw.z = gz; gw.y = computeSupportY(gx, posY + 0.5f, gz, false);
        gw.yaw = wyaw; gw.deployScale = 0f; gw.hp = gw.maxHp = 320f;
        glooWalls.add(gw);
        while (glooWalls.size() > 10) glooWalls.remove(0);
        spawnBurst(gx, gw.y + 0.2f, gz, 14, 0.42f, 0.33f, 0.22f);
        if (sound != null) sound.playShieldRise();
        screenShake = Math.max(screenShake, 0.3f);
    }

    public final List<float[]> airstrikes = new ArrayList<float[]>();   // {x, z, delay}
    private boolean leapNoFall = false;

    /** per-frame skill timers, regen and artillery. */
    private void updateSkills(float dt) {
        if (skillCd > 0f) skillCd -= dt;
        if (skillFlash > 0f) skillFlash -= dt * 2f;
        if (scanT > 0f) scanT -= dt;
        if (decoyT > 0f) decoyT -= dt;
        if (skillT > 0f) {
            skillT -= dt;
            int k = Heroes.SK[playerHuman];
            float regen = k == Heroes.SK_HEAL ? 4f : k == Heroes.SK_RUSH ? 3f : k == Heroes.SK_LANGAR ? 6f : k == Heroes.SK_SANJEEVANI ? 12f : 0f;
            if (regen > 0f && hp > 0 && hp < maxHp) {
                skillRegenAcc += dt * regen;
                if (skillRegenAcc >= 1f) { int add = (int) skillRegenAcc; skillRegenAcc -= add; hp = Math.min(maxHp, hp + add); }
            }
        }
        if (onGround && velY <= 0f && skillT <= 0f) leapNoFall = false;
        for (int i = airstrikes.size() - 1; i >= 0; i--) {
            float[] a = airstrikes.get(i);
            a[2] -= dt;
            if (a[2] <= 0f) {
                airstrikes.remove(i);
                float y = computeSupportY(a[0], 200f, a[1], false);
                explodeAt(a[0], y + 0.3f, a[1], 8f, 150f, "BRAHMASTRA", true);
            }
        }
    }

    /** damage multiplier for the player's outgoing gun damage */
    private float skillDmgOut(boolean headshot) {
        float m = 1f;
        if (skillOn(Heroes.SK_RAGE)) m *= 1.35f;
        if (headshot && skillOn(Heroes.SK_HITMAN)) m *= 1.5f;
        return m;
    }

    /** speed multiplier from hero skills */
    public float skillSpeedMul() {
        if (skillT <= 0f) return 1f;
        int k = Heroes.SK[playerHuman];
        return k == Heroes.SK_SPRINT ? 1.65f : k == Heroes.SK_RUSH ? 1.4f : k == Heroes.SK_SMOKE ? 1.3f : 1f;
    }

    /** Bot uses its hero's skill in a simplified way when hurt. */
    private void botSkill(Enemy e, float dt) {
        if (e.botSkillCd > 0f) { e.botSkillCd -= dt; }
        if (e.botIronT > 0f) e.botIronT -= dt;
        if (e.botSkillCd <= 0f && e.hp < e.maxHp * 0.45f) {
            e.botSkillCd = 35f + rng.nextFloat() * 20f;
            e.hp = Math.min(e.maxHp, e.hp + 35f);
            e.botIronT = 4f;
            spawnBurst(e.x, e.visualY + 1.2f, e.z, 10, 0.3f, 1f, 0.5f);
        }
    }

    /** One bot shoots another bot (visible bot-vs-bot battles near the player). */
    private void botShootsBot(Enemy e, Enemy o, float dist3D) {
        float hitProb = clamp(0.42f - dist3D * 0.006f - o.crouchBlend * 0.08f, 0.08f, 0.45f);
        if (rng.nextFloat() >= hitProb) return;
        float dmg = (e.type == 3 ? 15f : (e.weaponType == W_SHOTGUN && dist3D < 8f ? 22f : 11f)) * (o.botIronT > 0f ? 0.6f : 1f);
        o.hp -= dmg;
        o.hurtFlash = 0.15f;
        if (o.tgBot == null || rng.nextFloat() < 0.6f) { o.tgBot = e; o.engaged = true; }
        if (o.hp <= 0f) {
            e.kills++;
            e.tgBot = null;
            if (br != null) br.killBot(o, e, WEAPON_NAMES[e.weaponType]);
            else { o.alive = false; o.hp = 0f; o.deathAnim = 0.001f; o.deathTimer = 2.5f; }
            spawnBurst(o.x, o.visualY + 1.0f, o.z, 10, 1.0f, 0.55f, 0.2f);
        }
    }

    /** Rescan: nearest hostile bot this bot can fight (solo BR / training: everyone is an enemy). */
    private void botPickBotTarget(Enemy e, boolean bigMap) {
        if (e.tgBot != null && (!e.tgBot.alive || e.tgBot.airPhase != AIR_NONE)) e.tgBot = null;
        if (e.tgScan < 1f) return;          // throttled: rescan ~every 0.6 s (tgScan += 1.6*dt per frame)
        e.tgScan = 0f;
        boolean freeForAll = gameMode == Level.MODE_CLASSIC_BR;
        float pdx = e.x - posX, pdz = e.z - posZ;
        // far bots keep the cheap abstract skirmish model (BattleRoyale.coarseBot) -> no extra AI cost
        if (!freeForAll || (bigMap && pdx * pdx + pdz * pdz > 200f * 200f)) { e.tgBot = null; return; }
        float r = bigMap ? 75f : 30f, best = r * r;
        Enemy pick = null;
        for (int i = 0; i < enemies.size(); i++) {
            Enemy o = enemies.get(i);
            if (o == e || !o.alive || o.dummy || o.remote || o.airPhase != AIR_NONE) continue;
            if (lanMatch && o.team == e.team) continue;
            float d2 = (o.x - e.x) * (o.x - e.x) + (o.z - e.z) * (o.z - e.z);
            if (d2 < best) { best = d2; pick = o; }
        }
        if (pick != null) e.tgBot = pick;
    }

    private void awardGold(boolean win) {
        if (gameMode == Level.MODE_TRAINING) return;
        int g = coinsEarnedTotal / 4 + kills * 15 + (win ? 300 : 60) + (rakshas != null ? rakshas.killedByPlayer * 250 : 0);
        lastGoldAward = g;
        gold += g;
        prefs.edit().putInt("gold", gold).apply();
    }

    // ---- v7 Gold Royale lucky draw (lobby) ----
    public static final int ROYALE_COST = 100;
    /** prize slot: {kind (0 skin, 1 gold), value} */
    public static final int[][] ROYALE_PRIZES = {{0, 1}, {1, 50}, {0, 2}, {1, 150}, {0, 3}, {1, 20}, {0, 4}, {1, 300}};
    private static final int[] ROYALE_WEIGHT = {10, 22, 12, 15, 10, 20, 6, 5};
    public String royaleResult = "";

    /** Spends gold and rolls a prize. Returns the winning slot or -1 when short of gold. Reward applied immediately. */
    public synchronized int goldRoyaleSpin() {
        if (gold < ROYALE_COST) return -1;
        gold -= ROYALE_COST;
        int tot = 0;
        for (int w : ROYALE_WEIGHT) tot += w;
        int r = rng.nextInt(tot), slot = 0;
        for (int i = 0; i < ROYALE_WEIGHT.length; i++) { r -= ROYALE_WEIGHT[i]; if (r < 0) { slot = i; break; } }
        int[] pz = ROYALE_PRIZES[slot];
        if (pz[0] == 0) {
            int bit = 1 << pz[1];
            if ((ownedSkins & bit) != 0) { gold += 80; royaleResult = "DUPLICATE " + IslandRenderer.CHUTE_NAMES[pz[1]] + " \u2192 +80 GEMS"; }
            else { ownedSkins |= bit; chuteSkin = pz[1]; royaleResult = "NEW PARACHUTE: " + IslandRenderer.CHUTE_NAMES[pz[1]] + "!"; }
        } else {
            gold += pz[1];
            royaleResult = "+" + pz[1] + " GEMS";
        }
        saveCosmetics();
        return slot;
    }

    public synchronized void equipChute(int skin) {
        if (skin >= 0 && skin < IslandRenderer.CHUTE_SKINS && (ownedSkins & (1 << skin)) != 0) { chuteSkin = skin; saveCosmetics(); }
    }

    public void saveCosmetics() {
        prefs.edit().putInt("gold", gold).putInt("chute_skin", chuteSkin).putInt("owned_skins", ownedSkins).apply();
    }

    /** Called by the Rakshas smash: damage + knockback. */
    public void rakshasHitPlayer(int dmg, float nx, float nz) {
        lastHitBy = "RAKSHAS";
        applyPlayerDamage(dmg, false);
        if (drivingVehicle == null) {
            velX += nx * 9f; velZ += nz * 9f; velY = Math.max(velY, 5.5f);
            onGround = false;
        }
        if (hp <= 0) onPlayerKilled("RAKSHAS");
    }

    public synchronized void cycleGrenade() {
        grenadeMode = 1 - grenadeMode;
        if (sound != null) sound.uiConfirm();
        showBanner(grenadeMode == 0 ? "FRAG GRENADE SELECTED (x" + fragCount + ")" : "SMOKE GRENADE SELECTED (x" + smokeCount + ")");
    }

    public synchronized void throwGrenade() {
        if (screen != SCREEN_PLAYING || drivingVehicle != null || airPhase != AIR_NONE) return;
        int t = grenadeMode;
        if (t == 0 && fragCount <= 0) { if (smokeCount > 0) t = 1; else { showBanner("NO GRENADES - BUY AT A GX SHOP"); return; } }
        if (t == 1 && smokeCount <= 0) { if (fragCount > 0) t = 0; else { showBanner("NO GRENADES - BUY AT A GX SHOP"); return; } }
        if (t == 0) fragCount--; else smokeCount--;
        Grenade g = new Grenade();
        g.type = t;
        float cp = (float) Math.cos(pitch);
        float dx = (float) Math.sin(yaw) * cp, dy = (float) Math.sin(pitch), dz = (float) Math.cos(yaw) * cp;
        float sp = 17f;
        g.x = posX + dx * 0.6f; g.y = getPlayerEyeY() - 0.1f; g.z = posZ + dz * 0.6f;
        g.vx = dx * sp + velX * 0.5f; g.vy = dy * sp + 4.5f; g.vz = dz * sp + velZ * 0.5f;
        g.fuse = t == 0 ? 3.0f : 1.6f;
        grenades.add(g);
        if (sound != null) sound.playPin();
        weaponRecoil = 0.5f;
    }

    private void updateV7(float dt) {
        if (coinFlash > 0f) coinFlash -= dt * 1.5f;
        if (shopMsgT > 0f) shopMsgT -= dt;
        // ---- grenades
        for (int i = grenades.size() - 1; i >= 0; i--) {
            Grenade g = grenades.get(i);
            g.fuse -= dt;
            if (!g.resting) {
                g.vy -= 19f * dt;
                float nx = g.x + g.vx * dt, ny = g.y + g.vy * dt, nz = g.z + g.vz * dt;
                // walls: reflect on the dominant axis
                if (collides3D(nx, ny - 0.1f, g.z, 0.12f, 0.2f, null)) { g.vx = -g.vx * 0.45f; nx = g.x; bounceFx(g); }
                if (collides3D(g.x, ny - 0.1f, nz, 0.12f, 0.2f, null)) { g.vz = -g.vz * 0.45f; nz = g.z; bounceFx(g); }
                float floor = computeSupportY(nx, g.y + 0.3f, nz, true);
                if (ny <= floor + 0.08f) {
                    ny = floor + 0.08f;
                    if (Math.abs(g.vy) > 2.5f) bounceFx(g);
                    g.vy = -g.vy * 0.35f;
                    g.vx *= 0.6f; g.vz *= 0.6f;
                    if (Math.abs(g.vy) < 1.2f && g.vx * g.vx + g.vz * g.vz < 0.6f) g.resting = true;
                }
                g.x = nx; g.y = ny; g.z = nz;
                g.spin += dt * 12f;
            }
            if (g.fuse <= 0f) {
                grenades.remove(i);
                if (g.type == 0) {
                    explodeAt(g.x, g.y + 0.3f, g.z, 7.5f, 135f, "FRAG GRENADE", g.byPlayer);
                } else {
                    SmokeCloud c = new SmokeCloud();
                    c.x = g.x; c.y = g.y; c.z = g.z; c.radius = 7.5f; c.life = c.maxLife;
                    smokes.add(c);
                    if (sound != null) sound.playSmoke((float) Math.hypot(posX - g.x, posZ - g.z));
                }
            }
        }
        for (int i = smokes.size() - 1; i >= 0; i--) {
            SmokeCloud c = smokes.get(i);
            c.life -= dt;
            if (c.life <= 0f) smokes.remove(i);
        }
        for (int i = blasts.size() - 1; i >= 0; i--) {
            float[] b = blasts.get(i);
            b[4] += dt;
            if (b[4] > 0.9f) blasts.remove(i);
        }
        // ---- stashes & shop terminals proximity
        nearStash = null;
        nearKiosk = null;
        if (drivingVehicle == null && airPhase == AIR_NONE) {
            for (int i = 0; i < stashes.size(); i++) {
                Stash st = stashes.get(i);
                if (st.opened) continue;
                float dx = st.x - posX, dz = st.z - posZ;
                if (dx * dx + dz * dz < 2.4f * 2.4f && Math.abs(st.y - posY) < 1.8f) { nearStash = st; break; }
            }
            for (int i = 0; i < kiosks.size(); i++) {
                Kiosk k = kiosks.get(i);
                float dx = k.x - posX, dz = k.z - posZ;
                if (dx * dx + dz * dz < 3.2f * 3.2f && Math.abs(k.y - posY) < 2f) { nearKiosk = k; break; }
            }
        }
        // ---- v8 food stalls + active food buff
        nearStall = null;
        for (int i = 0; i < foodStalls.size(); i++) {
            FoodStall f = foodStalls.get(i);
            if (f.cooldown > 0f) f.cooldown -= dt;
            if (nearStall == null && drivingVehicle == null && airPhase == AIR_NONE) {
                float dx = f.x - posX, dz = f.z - posZ;
                if (dx * dx + dz * dz < 4.6f * 4.6f && Math.abs(f.y - posY) < 2.2f) nearStall = f;
            }
        }
        if (buffFlash > 0f) buffFlash -= dt;
        if (buffTimer > 0f) {
            buffTimer -= dt;
            if (buffType == BUFF_REGEN && hp > 0 && hp < maxHp) {
                regenAcc += dt * 3f;
                if (regenAcc >= 1f) { int add = (int) regenAcc; regenAcc -= add; hp = Math.min(maxHp, hp + add); }
            }
            if (buffTimer <= 0f) { buffTimer = 0f; showBanner(BUFF_NAME[buffType] + " WORE OFF"); buffType = BUFF_NONE; }
        }
        if (nearKiosk == null) shopOpen = false;
        // ---- wrecked vehicle smoke
        for (int i = 0; i < vehicles.size(); i++) {
            Vehicle v = vehicles.get(i);
            if (VehicleTypes.isWater(v.type) && v != drivingVehicle && !v.wrecked) {
                v.bob += dt;
                v.y = SWIM_Y + 0.05f + (float) Math.sin(v.bob * 1.7f) * 0.07f;
                v.pitch = (float) Math.sin(v.bob * 1.1f) * 0.03f;
                v.roll = (float) Math.sin(v.bob * 0.9f) * 0.04f;
            }
            if (!v.wrecked && v.hp > 0f && v.hp < v.maxHp * 0.3f) v.burn += dt;
            if (!v.wrecked && v.hp <= 0f) destroyVehicle(v, false);
            if ((v.wrecked || v.burn > 0f) && particles.size() < 700 && rng.nextFloat() < dt * 6f
                    && Math.abs(v.x - posX) + Math.abs(v.z - posZ) < 220f) {
                Particle pt = new Particle();
                pt.x = v.x + (rng.nextFloat() - 0.5f); pt.y = v.y + VehicleTypes.HEIGHT[v.type] * 0.7f; pt.z = v.z + (rng.nextFloat() - 0.5f);
                pt.vx = (rng.nextFloat() - 0.5f) * 0.6f; pt.vy = 1.6f + rng.nextFloat(); pt.vz = (rng.nextFloat() - 0.5f) * 0.6f;
                pt.maxLife = pt.life = 1.6f; pt.size = 0.35f + rng.nextFloat() * 0.3f;
                boolean fire = v.wrecked && rng.nextFloat() < 0.35f;
                pt.r = fire ? 1f : 0.16f; pt.g = fire ? 0.45f : 0.15f; pt.b = fire ? 0.08f : 0.15f;
                particles.add(pt);
            }
        }
        if (rakshas != null && screen == SCREEN_PLAYING) rakshas.update(dt);
    }

    private void bounceFx(Grenade g) {
        if (sound != null) sound.playBounce((float) Math.hypot(posX - g.x, posZ - g.z));
    }

    public synchronized void openStash() {
        Stash st = nearStash;
        if (st == null || st.opened) return;
        st.opened = true;
        int c = st.tier >= 2 ? 300 : (st.tier == 1 ? 200 : 140);
        int[] pool = st.tier >= 2 ? new int[]{Level.PK_AWM, Level.PK_SCAR, Level.PK_VEST, Level.PK_HELMET, Level.PK_FRAG}
                : new int[]{Level.PK_SCAR, Level.PK_MEDKIT, Level.PK_GLOO, Level.PK_SMOKE, Level.PK_FRAG, Level.PK_VEST};
        for (int i = 0; i < 3; i++) {
            Pickup p = new Pickup();
            p.type = pool[rng.nextInt(pool.length)];
            float a = st.yaw + 1.2f + i * 0.9f;
            p.x = st.x + (float) Math.sin(a) * 1.3f; p.z = st.z + (float) Math.cos(a) * 1.3f;
            p.y = computeSupportY(p.x, st.y + 0.8f, p.z, false);
            p.premium = true; p.respawnTimer = 1e9f;
            pickups.add(p);
        }
        if (sound != null) { sound.playCreak(); sound.playCrateOpen(); }
        spawnBurst(st.x, st.y + 0.6f, st.z, 16, 1f, 0.82f, 0.25f);
        addCoins(c, "HIDDEN STASH FOUND!");
    }

    /** v8: eat the local speciality at a street-food stall -> heal + timed buff. */
    public synchronized void eatFood() {
        FoodStall f = nearStall;
        if (f == null || screen != SCREEN_PLAYING) return;
        if (f.cooldown > 0f) {
            showBanner(f.food + " IS BEING COOKED... " + (int) Math.ceil(f.cooldown) + "s");
            if (sound != null) sound.playTick();
            return;
        }
        int before = hp;
        hp = Math.min(maxHp, hp + f.hp);
        buffType = f.buff;
        buffTimer = BUFF_DURATION;
        buffFlash = 1.6f;
        regenAcc = 0f;
        f.cooldown = STALL_COOLDOWN;
        foodsEaten++;
        lastFood = f.food;
        pickupFlashTimer = 0.4f;
        if (sound != null) { sound.playPickup(); sound.uiConfirm(); }
        spawnBurst(f.x, f.y + 1.6f, f.z, 18, 1f, 0.62f, 0.12f);
        showBanner("YUM! " + f.food + " (" + f.city.toUpperCase() + ")  +" + (hp - before) + " HP  \u2022  " + BUFF_NAME[buffType]);
    }

    public float buffSpeedMul() { return buffTimer > 0f && buffType == BUFF_SPEED ? 1.25f : 1f; }

    public synchronized void setShopOpen(boolean open) {
        shopOpen = open && nearKiosk != null;
        if (sound != null) sound.uiConfirm();
    }

    public synchronized void buyItem(int idx) {
        if (!shopOpen || idx < 0 || idx >= SHOP_NAMES.length) return;
        int price = SHOP_PRICE[idx];
        if (coins < price) { shopMsg = "NOT ENOUGH GEMS (" + coins + "/" + price + ")"; shopMsgT = 2f; if (sound != null) sound.playTick(); return; }
        int arg = SHOP_ARG[idx];
        switch (SHOP_KIND[idx]) {
            case 0: equipLootWeapon(arg, arg == W_AWM ? 15 : 90, SHOP_NAMES[idx] + " PURCHASED!"); break;
            case 1:
                reserveAmmo[W_SHOTGUN] += 16; reserveAmmo[W_MP40] += 120; reserveAmmo[W_SCAR] += 120; reserveAmmo[W_AWM] += 12;
                break;
            case 2: if (medkitCount >= MED_CAP) { shopMsg = "MEDKITS FULL"; shopMsgT = 2f; return; } medkitCount = Math.min(MED_CAP, medkitCount + 2); break;
            case 3: vestLevel = 3; vestHp = 100f; break;
            case 4: helmetLevel = 3; helmetHp = 100f; break;
            case 5: if (glooCount >= GLOO_CAP) { shopMsg = "SHIELD WALLS FULL"; shopMsgT = 2f; return; } glooCount = Math.min(GLOO_CAP, glooCount + 3); break;
            case 6: fragCount = Math.min(FRAG_CAP, fragCount + 2); break;
            case 7: smokeCount = Math.min(SMOKE_CAP, smokeCount + 2); break;
            case 8: {
                Kiosk k = nearKiosk;
                Vehicle v = new Vehicle();
                v.type = arg;
                float fx = (float) Math.sin(k.yaw), fz = (float) Math.cos(k.yaw);
                float off = 4.5f + VehicleTypes.HALF_L[arg] * 0.5f;
                v.x = k.x + fx * off; v.z = k.z + fz * off;
                v.yaw = k.yaw + 1.5708f;
                v.y = groundY(v.x, v.z);
                v.hp = v.maxHp = VehicleTypes.HP[arg];
                vehicles.add(v);
                spawnBurst(v.x, v.y + 1f, v.z, 20, 1f, 0.8f, 0.3f);
                break;
            }
            case 9: {
                if (br == null) { shopMsg = "AIRDROPS ONLY ON BHARAT MAP"; shopMsgT = 2f; return; }
                br.callAirdrop(nearKiosk.x + 12f, nearKiosk.z + 12f);
                break;
            }
        }
        coins -= price;
        shopMsg = SHOP_NAMES[idx] + " PURCHASED!"; shopMsgT = 2f;
        if (sound != null) { sound.playCoin(); sound.uiConfirm(); }
    }
}
