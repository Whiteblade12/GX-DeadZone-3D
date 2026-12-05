package com.godex.gxfps;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Core 3D game simulation: 3 locations, interactive 3D lobby state, full 3D look
 * (yaw + pitch), headshot-capable 3D raycast ballistics, tracers, brass shells,
 * 3D physics particles, BFS flow-field tactical AI, and wave progression.
 */
public class GameState {

    public static final int MENU = 0;
    public static final int PLAYING = 1;
    public static final int OVER = 2;

    private static final int N = Level.N;
    public static final float EYE_H = 1.58f;

    public static final String[] WNAME = {"M9 TACTICAL", "M870 BREACHER", "MK18 CARBINE"};
    public static final String[] WSHORT = {"PISTOL", "SHOTGUN", "CARBINE"};
    private static final float[] WRATE = {0.28f, 0.86f, 0.105f};
    private static final int[] WDMG = {25, 14, 18};
    private static final int[] WPELLETS = {1, 8, 1};
    private static final float[] WSPREAD = {0.010f, 0.072f, 0.024f};

    // ---------------------------------------------------------------- 3D entities
    public static class Enemy {
        public int type;                 // 0 Raider, 1 Spec-Ops Soldier, 2 Heavy Juggernaut
        public float x, y;               // ground X, Z in 3D world
        public float yaw;                // 3D facing angle (radians, 0 = +Z)
        public float hp, maxHp, speed, radius, scale, reach;
        public float cd, atkT, hurtT, animT, deadT;
        public float moveSpeedCur;       // smoothed speed for leg stride blend
        public int dmg, score;
        public boolean dead;
        public boolean fallBack;         // death fall direction
    }

    public static class Pick {
        public int type;                 // 0 medkit, 1 ammo, 2 shotgun, 3 carbine
        public float x, y, respawn, life;
        public boolean active, temp;
    }

    public static class Prop {
        public int type;                 // 0 crate, 1 barrel, 2 sandbag
        public float x, y;
    }

    public static class Particle {
        public float x, y, z;
        public float vx, vy, vz;
        public float life, maxLife, size;
        public float r, g, b;
    }

    public static class Tracer {
        public float x0, y0, z0;
        public float x1, y1, z1;
        public float life, maxLife;
        public float r, g, b;
    }

    public static class Shell {
        public float x, y, z;
        public float vx, vy, vz;
        public float rot, vrot, life;
    }

    // ---------------------------------------------------------------- state fields
    public final Object inputLock = new Object();
    public final Random rnd = new Random();
    private final SharedPreferences prefs;
    public final SoundEngine sound = new SoundEngine();

    public volatile int state = MENU;

    // ---- Lobby interactive state
    public int mapIndex = 0;
    public volatile boolean mapDirty = true;
    public int lobbyWeapon = 2;          // preview MK18 Carbine by default in lobby
    public float lobbyYaw = 22f;         // user can spin 3D operator in lobby!
    public boolean showHelp = false;

    // ---- Input (HudView -> GameState)
    public volatile float moveF, moveS;
    public volatile boolean fire, tap, switchTap;
    public volatile int selectWeaponReq = -1;
    public float lookYawAccum, lookPitchAccum;

    // ---- World
    public final int[][] map = new int[N][N];
    private final int[][] flow = new int[N][N];
    private final int[] bfsQ = new int[N * N];
    public final List<Enemy> enemies = new ArrayList<Enemy>();
    public final List<Pick> picks = new ArrayList<Pick>();
    public final List<Prop> props = new ArrayList<Prop>();
    public final List<Particle> particles = new ArrayList<Particle>();
    public final List<Tracer> tracers = new ArrayList<Tracer>();
    public final List<Shell> shells = new ArrayList<Shell>();

    // ---- Player
    public float posX, posY;
    public float ang;                    // horizontal yaw (radians)
    public float pitch;                  // vertical pitch (radians, -0.58 .. +0.58)
    public float dirX, dirY;             // horizontal forward unit vector (cos(ang), sin(ang))
    public float hp, hpTrail;
    public float bobT, moveAmt, stepAcc;
    public float recoil, flashT, fireCd, pumpAnim;
    public float hitMarker;
    public boolean critMarker;
    public float hitFlash, hurtAngle, shake;
    public int weapon;
    public final boolean[] own = new boolean[3];
    public final int[] ammo = new int[3];

    // ---- Wave & score
    public float time, overTime, flowT, growlT, waveDelay, spawnT, popT, killFeedT;
    public int wave, toSpawn, kills, headshots, score, best, bestWave;
    public String popText = "";
    public String killFeedText = "";
    public boolean newBest;
    public float swayX, swayY, lastAng, lastPitch;

    public GameState(Context context) {
        prefs = context.getSharedPreferences("gxfps", Context.MODE_PRIVATE);
        best = prefs.getInt("best", 0);
        bestWave = prefs.getInt("bestWave", 0);
        mapIndex = prefs.getInt("mapIndex", 0);
        if (mapIndex < 0 || mapIndex >= Level.MAP_COUNT) mapIndex = 0;
        loadMap(mapIndex);
    }

    public synchronized void selectMap(int idx) {
        if (idx < 0 || idx >= Level.MAP_COUNT) return;
        if (mapIndex != idx) {
            mapIndex = idx;
            prefs.edit().putInt("mapIndex", mapIndex).apply();
            loadMap(mapIndex);
            mapDirty = true;
        }
    }

    public synchronized void loadMap(int idx) {
        String[] rows = Level.MAPS[idx];
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                map[y][x] = rows[y].charAt(x) - '0';
            }
        }
        resetWorld();
        mapDirty = true;
    }

    public void startSound() {
        sound.start();
    }

    public void stopSound() {
        sound.setAmbient(false, 0f);
        sound.stop();
    }

    public void clearInput() {
        moveF = 0f;
        moveS = 0f;
        fire = false;
    }

    public synchronized void returnToLobby() {
        clearInput();
        sound.setAmbient(false, 0f);
        state = MENU;
        showHelp = false;
    }

    public void resetWorld() {
        float[] st = Level.PLAYER_START[mapIndex];
        posX = st[0];
        posY = st[1];
        ang = st[2];
        pitch = 0f;
        hp = 100f;
        hpTrail = 100f;
        weapon = 0;
        own[0] = true;
        own[1] = false;
        own[2] = false;
        ammo[0] = -1;
        ammo[1] = 0;
        ammo[2] = 0;

        enemies.clear();
        picks.clear();
        props.clear();
        particles.clear();
        tracers.clear();
        shells.clear();

        float[][] prData = Level.PROPS[mapIndex];
        for (int i = 0; i < prData.length; i++) {
            Prop pr = new Prop();
            pr.type = (int) prData[i][0];
            pr.x = prData[i][1];
            pr.y = prData[i][2];
            props.add(pr);
        }
        float[][] pkData = Level.PICKUPS[mapIndex];
        for (int i = 0; i < pkData.length; i++) {
            Pick pk = new Pick();
            pk.type = (int) pkData[i][0];
            pk.x = pkData[i][1];
            pk.y = pkData[i][2];
            pk.active = true;
            picks.add(pk);
        }

        wave = 0;
        toSpawn = 0;
        kills = 0;
        headshots = 0;
        score = 0;
        waveDelay = 1.2f;
        spawnT = 0f;
        recoil = 0f;
        flashT = 0f;
        fireCd = 0f;
        pumpAnim = 0f;
        hitFlash = 0f;
        hitMarker = 0f;
        shake = 0f;
        flowT = 0f;
        killFeedT = 0f;
        swayX = 0f;
        swayY = 0f;
        lastAng = ang;
        lastPitch = 0f;
        updateDir();
    }

    private void updateDir() {
        dirX = (float) Math.cos(ang);
        dirY = (float) Math.sin(ang);
    }

    public void startGame() {
        resetWorld();
        state = PLAYING;
        newBest = false;
        showHelp = false;
        clearInput();
        sound.play(SoundEngine.WAVE);
        sound.setAmbient(true, 0.12f);
        setPopup(Level.NAMES[mapIndex]);
    }

    private void gameOver() {
        state = OVER;
        overTime = time;
        fire = false;
        sound.setAmbient(false, 0f);
        sound.play(SoundEngine.DIE);
        SharedPreferences.Editor ed = null;
        if (score > best) {
            best = score;
            newBest = true;
            ed = prefs.edit().putInt("best", best);
        }
        if (wave > bestWave) {
            bestWave = wave;
            if (ed == null) ed = prefs.edit();
            ed.putInt("bestWave", bestWave);
        }
        if (ed != null) ed.apply();
    }

    private void setPopup(String s) {
        popText = s;
        popT = 2.2f;
    }

    private void setKillFeed(String s) {
        killFeedText = s;
        killFeedT = 1.6f;
    }

    // ---------------------------------------------------------------- frame update
    public void update(float dt) {
        time += dt;
        if (tap) {
            tap = false;
            if (state == MENU) {
                startGame();
                return;
            } else if (state == OVER && time - overTime > 0.9f) {
                startGame();
                return;
            }
        }
        if (popT > 0f) popT = Math.max(0f, popT - dt);
        if (killFeedT > 0f) killFeedT = Math.max(0f, killFeedT - dt);
        if (hitMarker > 0f) hitMarker = Math.max(0f, hitMarker - dt);
        if (hitFlash > 0f) hitFlash = Math.max(0f, hitFlash - dt * 1.9f);
        if (shake > 0f) shake = Math.max(0f, shake - dt * 3.2f);
        if (flashT > 0f) flashT = Math.max(0f, flashT - dt);
        if (recoil > 0f) recoil = Math.max(0f, recoil - dt * 7.5f);
        if (pumpAnim > 0f) pumpAnim = Math.max(0f, pumpAnim - dt * 2.2f);

        if (hpTrail > hp) {
            hpTrail = Math.max(hp, hpTrail - dt * 38f);
        } else {
            hpTrail = hp;
        }

        updateVfx(dt);

        if (state == MENU) {
            moveAmt = 0f;
            return;
        }
        if (state == OVER) {
            for (int i = 0; i < enemies.size(); i++) {
                Enemy e = enemies.get(i);
                if (e.dead) e.deadT += dt;
            }
            moveAmt = 0f;
            return;
        }
        updatePlaying(dt);
    }

    private void updatePlaying(float dt) {
        float lookX, lookY;
        synchronized (inputLock) {
            lookX = lookYawAccum;
            lookY = lookPitchAccum;
            lookYawAccum = 0f;
            lookPitchAccum = 0f;
        }
        ang += lookX * 4.5f;
        pitch = clamp(pitch - lookY * 3.1f, -0.56f, 0.56f);
        updateDir();

        float dAng = ang - lastAng;
        float dPitch = pitch - lastPitch;
        lastAng = ang;
        lastPitch = pitch;
        swayX = clamp(swayX * 0.84f - dAng * 26f, -1.6f, 1.6f);
        swayY = clamp(swayY * 0.84f - dPitch * 22f, -1.4f, 1.4f);

        // Movement
        float f = moveF, s = moveS;
        float mx = dirX * f + (-dirY) * s;
        float my = dirY * f + dirX * s;
        float ml = (float) Math.sqrt(mx * mx + my * my);
        moveAmt = Math.min(1f, ml);
        if (ml > 1f) {
            mx /= ml;
            my /= ml;
        }
        float spd = 3.45f * dt;
        movePlayer(mx * spd, my * spd);
        if (moveAmt > 0.1f) {
            bobT += dt * (6.5f + 4.2f * moveAmt);
            stepAcc += dt * moveAmt * 2.55f;
            if (stepAcc >= 1f) {
                stepAcc = 0f;
                sound.play(SoundEngine.STEP);
            }
        }

        // Weapon switch / direct slot tap
        int req = selectWeaponReq;
        if (req >= 0) {
            selectWeaponReq = -1;
            if (req < 3 && own[req] && ammo[req] != 0 && weapon != req) {
                weapon = req;
                recoil = 0.55f;
                sound.play(SoundEngine.CLICK);
            }
        }
        if (switchTap) {
            switchTap = false;
            cycleWeapon();
        }
        fireCd -= dt;
        if (fire && fireCd <= 0f) {
            shoot();
        }

        // Waves
        int alive = 0;
        for (int i = 0; i < enemies.size(); i++) {
            if (!enemies.get(i).dead) alive++;
        }
        if (toSpawn == 0 && alive == 0) {
            waveDelay -= dt;
            if (waveDelay <= 0f) {
                wave++;
                toSpawn = Math.min(42, 4 + wave * 3);
                spawnT = 0.55f;
                waveDelay = 3.2f;
                setPopup("WAVE " + wave);
                sound.play(SoundEngine.WAVE);
            }
        }
        spawnT -= dt;
        if (toSpawn > 0 && spawnT <= 0f && alive < 14) {
            spawnEnemy();
            toSpawn--;
            spawnT = Math.max(0.55f, 1.65f - wave * 0.085f);
        }
        sound.setAmbient(true, Math.min(1f, (alive + toSpawn) / 14f));

        // BFS flow field
        flowT -= dt;
        if (flowT <= 0f) {
            flowT = 0.25f;
            computeFlow();
        }

        // Enemies
        growlT -= dt;
        for (int i = enemies.size() - 1; i >= 0; i--) {
            Enemy e = enemies.get(i);
            if (e.dead) {
                e.deadT += dt;
                if (e.deadT > 5.5f) enemies.remove(i);
                continue;
            }
            updateEnemy(e, dt);
            if (state != PLAYING) return;
        }
        separateEnemies();
        swayX *= 0.90f;
        swayY *= 0.90f;

        // Pickups
        for (int i = picks.size() - 1; i >= 0; i--) {
            Pick pk = picks.get(i);
            if (!pk.active) {
                if (!pk.temp) {
                    pk.respawn -= dt;
                    if (pk.respawn <= 0f) pk.active = true;
                }
                continue;
            }
            if (pk.temp) {
                pk.life -= dt;
                if (pk.life <= 0f) {
                    picks.remove(i);
                    continue;
                }
            }
            float dx = pk.x - posX, dy = pk.y - posY;
            if (dx * dx + dy * dy < 0.62f) {
                if (collect(pk)) {
                    if (pk.temp) {
                        picks.remove(i);
                    } else {
                        pk.active = false;
                        pk.respawn = 40f;
                    }
                }
            }
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void cycleWeapon() {
        for (int k = 1; k <= 3; k++) {
            int w = (weapon + k) % 3;
            if (own[w] && ammo[w] != 0) {
                weapon = w;
                recoil = 0.55f;
                sound.play(SoundEngine.CLICK);
                return;
            }
        }
    }

    private boolean collect(Pick pk) {
        switch (pk.type) {
            case 0:
                if (hp >= 100f) return false;
                hp = Math.min(100f, hp + 38f);
                setPopup("+38 MEDKIT");
                break;
            case 1:
                ammo[2] += 35;
                if (own[1]) ammo[1] += 8;
                setPopup("+AMMO");
                break;
            case 2:
                own[1] = true;
                ammo[1] += 12;
                weapon = 1;
                recoil = 0.5f;
                setPopup("M870 BREACHER");
                break;
            default:
                own[2] = true;
                ammo[2] += 50;
                weapon = 2;
                recoil = 0.5f;
                setPopup("MK18 CARBINE");
                break;
        }
        sound.play(SoundEngine.PICKUP);
        return true;
    }

    // ---------------------------------------------------------------- collision & raycasting
    private boolean freeAt(float x, float y, float r) {
        int x0 = (int) (x - r), x1 = (int) (x + r), y0 = (int) (y - r), y1 = (int) (y + r);
        if (x0 < 0 || y0 < 0 || x1 >= N || y1 >= N) return false;
        if (map[y0][x0] != 0 || map[y0][x1] != 0 || map[y1][x0] != 0 || map[y1][x1] != 0) {
            return false;
        }
        // Solid 3D props (crates, barrels, sandbags)
        for (int i = 0; i < props.size(); i++) {
            Prop pr = props.get(i);
            float dx = x - pr.x, dy = y - pr.y;
            float minR = r + 0.28f;
            if (dx * dx + dy * dy < minR * minR) return false;
        }
        return true;
    }

    private void movePlayer(float dx, float dy) {
        float r = 0.25f;
        if (freeAt(posX + dx, posY, r)) posX += dx;
        if (freeAt(posX, posY + dy, r)) posY += dy;
    }

    private void moveEnemy(Enemy e, float dx, float dy) {
        if (freeAt(e.x + dx, e.y, e.radius)) e.x += dx;
        if (freeAt(e.x, e.y + dy, e.radius)) e.y += dy;
    }

    private float castWall(float x, float y, float rdx, float rdy) {
        int mx = (int) x, my = (int) y;
        float ddx = Math.abs(rdx) < 1e-6f ? 1e30f : Math.abs(1f / rdx);
        float ddy = Math.abs(rdy) < 1e-6f ? 1e30f : Math.abs(1f / rdy);
        int stx, sty;
        float sdx, sdy;
        if (rdx < 0) {
            stx = -1; sdx = (x - mx) * ddx;
        } else {
            stx = 1; sdx = (mx + 1f - x) * ddx;
        }
        if (rdy < 0) {
            sty = -1; sdy = (y - my) * ddy;
        } else {
            sty = 1; sdy = (my + 1f - y) * ddy;
        }
        for (int i = 0; i < 80; i++) {
            boolean sideX;
            if (sdx < sdy) {
                sdx += ddx; mx += stx; sideX = true;
            } else {
                sdy += ddy; my += sty; sideX = false;
            }
            if (mx < 0 || my < 0 || mx >= N || my >= N) break;
            if (map[my][mx] > 0) {
                return sideX ? sdx - ddx : sdy - ddy;
            }
        }
        return 80f;
    }

    private boolean visible(float x0, float y0, float x1, float y1) {
        float dx = x1 - x0, dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) return true;
        return castWall(x0, y0, dx / len, dy / len) >= len;
    }

    private void computeFlow() {
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) flow[y][x] = -1;
        }
        int sx = (int) posX, sy = (int) posY;
        if (sx < 0 || sy < 0 || sx >= N || sy >= N) return;
        int head = 0, tail = 0;
        bfsQ[tail++] = sy * N + sx;
        flow[sy][sx] = 0;
        int[] ox = {1, -1, 0, 0};
        int[] oy = {0, 0, 1, -1};
        while (head < tail) {
            int cur = bfsQ[head++];
            int cx = cur % N, cy = cur / N;
            for (int k = 0; k < 4; k++) {
                int nx = cx + ox[k], ny = cy + oy[k];
                if (nx < 0 || ny < 0 || nx >= N || ny >= N) continue;
                if (map[ny][nx] != 0 || flow[ny][nx] != -1) continue;
                flow[ny][nx] = flow[cy][cx] + 1;
                bfsQ[tail++] = ny * N + nx;
            }
        }
    }

    // ---------------------------------------------------------------- enemies
    private void spawnEnemy() {
        float[][] spList = Level.SPAWNS[mapIndex];
        float[] bestSp = null;
        float bestD = -1f;
        for (int tries = 0; tries < 8; tries++) {
            float[] sp = spList[rnd.nextInt(spList.length)];
            float dx = sp[0] - posX, dy = sp[1] - posY;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            boolean seen = visible(sp[0], sp[1], posX, posY);
            float sc = d + (seen ? 0f : 6f);
            if (d > 6.5f && sc > bestD) {
                bestD = sc;
                bestSp = sp;
            }
        }
        if (bestSp == null) bestSp = spList[rnd.nextInt(spList.length)];

        Enemy e = new Enemy();
        float r = rnd.nextFloat();
        float soldierChance = Math.min(0.48f, 0.15f + (wave - 1) * 0.09f);
        float heavyChance = wave >= 3 ? Math.min(0.24f, (wave - 2) * 0.055f) : 0f;
        if (r < heavyChance) {
            e.type = 2;
            e.hp = 155f + wave * 9f;
            e.speed = 1.12f;
            e.radius = 0.30f;
            e.scale = 1.14f;
            e.reach = 1.15f;
            e.dmg = 24;
            e.score = 150;
        } else if (r < heavyChance + soldierChance) {
            e.type = 1;
            e.hp = 42f + wave * 2.5f;
            e.speed = 1.35f;
            e.radius = 0.24f;
            e.scale = 0.98f;
            e.reach = 0f;
            e.dmg = 8 + wave / 3;
            e.score = 65;
        } else {
            e.type = 0;
            e.hp = 45f + wave * 3f;
            e.speed = 1.72f + Math.min(0.9f, wave * 0.07f);
            e.radius = 0.24f;
            e.scale = 0.98f;
            e.reach = 0.92f;
            e.dmg = 11;
            e.score = 35;
        }
        e.maxHp = e.hp;
        e.x = bestSp[0];
        e.y = bestSp[1];
        e.yaw = (float) Math.atan2(posX - e.x, posY - e.y);
        e.cd = 0.7f + rnd.nextFloat() * 0.8f;
        e.animT = rnd.nextFloat() * 4f;
        enemies.add(e);
    }

    private static float turnToward(float cur, float target, float maxStep) {
        float diff = target - cur;
        while (diff > Math.PI) diff -= (float) (2.0 * Math.PI);
        while (diff < -Math.PI) diff += (float) (2.0 * Math.PI);
        if (Math.abs(diff) <= maxStep) return target;
        return cur + (diff > 0 ? maxStep : -maxStep);
    }

    private void updateEnemy(Enemy e, float dt) {
        if (e.atkT > 0f) e.atkT -= dt;
        if (e.hurtT > 0f) e.hurtT -= dt;
        if (e.cd > 0f) e.cd -= dt;

        float oldX = e.x, oldY = e.y;
        float dx = posX - e.x, dy = posY - e.y;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        boolean los = d < 15f && visible(e.x, e.y, posX, posY);
        float aimYaw = (float) Math.atan2(dx, dy);

        if (e.type == 1 && los && d < 10.5f) {
            if (d > 5.8f) {
                moveEnemy(e, dx / d * e.speed * 0.65f * dt, dy / d * e.speed * 0.65f * dt);
            } else if (d < 3.2f) {
                moveEnemy(e, -dx / d * e.speed * 0.55f * dt, -dy / d * e.speed * 0.55f * dt);
            } else {
                // Tactical strafe!
                float strafe = ((int) (e.animT * 0.7f) & 1) == 0 ? 1f : -1f;
                moveEnemy(e, (-dy / d) * strafe * e.speed * 0.45f * dt,
                             (dx / d) * strafe * e.speed * 0.45f * dt);
            }
            e.yaw = turnToward(e.yaw, aimYaw, dt * 8.5f);
            if (e.cd <= 0f) {
                e.cd = 0.95f + rnd.nextFloat() * 0.85f;
                e.atkT = 0.26f;
                sound.play(SoundEngine.ENEMY_SHOT);
                float sx = e.x + (float) Math.sin(e.yaw) * 0.52f;
                float sz = e.y + (float) Math.cos(e.yaw) * 0.52f;
                spawnTracer(sx, 1.32f, sz, posX + (rnd.nextFloat() - 0.5f) * 0.4f,
                        1.25f + (rnd.nextFloat() - 0.5f) * 0.3f,
                        posY + (rnd.nextFloat() - 0.5f) * 0.4f, 1.0f, 0.55f, 0.20f);
                float chance = Math.max(0.16f, 0.82f - d * 0.065f);
                if (rnd.nextFloat() < chance) {
                    hurtPlayer(e.dmg, e.x, e.y);
                }
            }
        } else {
            float tx, ty;
            int ex = (int) e.x, ey = (int) e.y;
            if ((los && d < 6.5f) || d < 1.6f || ex < 0 || ey < 0 || ex >= N || ey >= N || flow[ey][ex] <= 0) {
                tx = posX;
                ty = posY;
            } else {
                int cur = flow[ey][ex];
                int bx = ex, by = ey, bv = cur;
                for (int oy = -1; oy <= 1; oy++) {
                    for (int ox = -1; ox <= 1; ox++) {
                        if (ox == 0 && oy == 0) continue;
                        int nx = ex + ox, ny = ey + oy;
                        if (nx < 0 || ny < 0 || nx >= N || ny >= N) continue;
                        int v = flow[ny][nx];
                        if (v < 0 || v >= bv) continue;
                        if (ox != 0 && oy != 0 && (map[ey][nx] != 0 || map[ny][ex] != 0)) continue;
                        bv = v; bx = nx; by = ny;
                    }
                }
                tx = bx + 0.5f;
                ty = by + 0.5f;
            }
            float mx = tx - e.x, my = ty - e.y;
            float ml = (float) Math.sqrt(mx * mx + my * my);
            if (ml > 0.01f && !(e.reach > 0 && d < e.reach * 0.78f)) {
                moveEnemy(e, mx / ml * e.speed * dt, my / ml * e.speed * dt);
                float runYaw = (float) Math.atan2(mx, my);
                e.yaw = turnToward(e.yaw, los && d < 3.5f ? aimYaw : runYaw, dt * 8.0f);
            } else {
                e.yaw = turnToward(e.yaw, aimYaw, dt * 8.5f);
            }
            // Heavy Juggernaut also fires suppressive bursts at mid-range!
            if (e.type == 2 && los && d > 2.2f && d < 8.5f && e.cd <= 0f) {
                e.cd = 1.25f;
                e.atkT = 0.30f;
                sound.play(SoundEngine.ENEMY_SHOT);
                float sx = e.x + (float) Math.sin(e.yaw) * 0.65f;
                float sz = e.y + (float) Math.cos(e.yaw) * 0.65f;
                spawnTracer(sx, 1.15f, sz, posX, 1.25f, posY, 1.0f, 0.40f, 0.15f);
                if (rnd.nextFloat() < 0.45f) hurtPlayer(10, e.x, e.y);
            } else if (e.reach > 0 && d < e.reach && e.cd <= 0f) {
                e.cd = 0.88f;
                e.atkT = 0.36f;
                hurtPlayer(e.dmg, e.x, e.y);
            }
        }

        float moved = (float) Math.sqrt((e.x - oldX) * (e.x - oldX) + (e.y - oldY) * (e.y - oldY));
        float instSpeed = dt > 1e-4f ? moved / dt : 0f;
        e.moveSpeedCur = e.moveSpeedCur * 0.80f + Math.min(1f, instSpeed / Math.max(0.5f, e.speed)) * 0.20f;
        e.animT += dt * (0.4f + e.moveSpeedCur * 1.45f);

        if (growlT <= 0f && d < 9f && e.type != 1) {
            growlT = 3.5f + rnd.nextFloat() * 3f;
            sound.play(SoundEngine.GROWL);
        }
    }

    private void separateEnemies() {
        for (int i = 0; i < enemies.size(); i++) {
            Enemy a = enemies.get(i);
            if (a.dead) continue;
            for (int j = i + 1; j < enemies.size(); j++) {
                Enemy b = enemies.get(j);
                if (b.dead) continue;
                float dx = b.x - a.x, dy = b.y - a.y;
                float d2 = dx * dx + dy * dy;
                float min = a.radius + b.radius + 0.06f;
                if (d2 < min * min && d2 > 0.0001f) {
                    float d = (float) Math.sqrt(d2);
                    float push = (min - d) * 0.5f;
                    float nx = dx / d * push, ny = dy / d * push;
                    moveEnemy(a, -nx, -ny);
                    moveEnemy(b, nx, ny);
                }
            }
        }
    }

    private void hurtPlayer(int dmg, float srcX, float srcY) {
        if (state != PLAYING) return;
        hp -= dmg;
        hitFlash = 1f;
        hurtAngle = (float) Math.atan2(srcY - posY, srcX - posX) - ang;
        shake = Math.max(shake, 0.55f);
        sound.play(SoundEngine.HURT);
        if (hp <= 0f) {
            hp = 0f;
            gameOver();
        }
    }

    // ---------------------------------------------------------------- 3D shooting & VFX
    private void shoot() {
        int w = weapon;
        if (ammo[w] == 0) {
            fireCd = 0.3f;
            sound.play(SoundEngine.CLICK);
            if (w != 0) weapon = 0;
            return;
        }
        if (ammo[w] > 0) ammo[w]--;
        fireCd = WRATE[w];
        flashT = 0.065f;
        recoil = 1f;
        if (w == 1) pumpAnim = 1f;
        shake = Math.max(shake, w == 1 ? 0.32f : 0.11f);
        sound.play(w == 0 ? SoundEngine.PISTOL : (w == 1 ? SoundEngine.SHOTGUN : SoundEngine.RIFLE));

        // Eject spinning 3D brass shell casing from gun right side!
        spawnShell();

        // Slight upward recoil kick on pitch
        pitch = clamp(pitch + (w == 1 ? 0.032f : 0.011f), -0.56f, 0.56f);

        float rightX = -dirY, rightZ = dirX;
        float muzX = posX + dirX * 0.55f + rightX * 0.18f;
        float muzY = EYE_H - 0.14f + (float) Math.sin(pitch) * 0.45f;
        float muzZ = posY + dirY * 0.55f + rightZ * 0.18f;

        boolean hitAny = false;
        boolean critAny = false;

        for (int i = 0; i < WPELLETS[w]; i++) {
            float yawA = ang + (rnd.nextFloat() - 0.5f) * 2f * WSPREAD[w];
            float pitchA = pitch + (rnd.nextFloat() - 0.5f) * 1.6f * WSPREAD[w];
            float cp = (float) Math.cos(pitchA);
            float sp = (float) Math.sin(pitchA);
            float rdx = (float) Math.cos(yawA);
            float rdz = (float) Math.sin(yawA);
            // Horizontal slope: for unit horizontal step t, vertical y = EYE_H + t * tan(pitchA)
            float tanP = sp / Math.max(0.2f, cp);

            float maxT = castWall(posX, posY, rdx, rdz);
            // Check floor/ceiling intersection on horizontal distance t
            if (tanP < -0.001f) {
                float tFloor = (0.02f - EYE_H) / tanP;
                if (tFloor > 0.1f && tFloor < maxT) maxT = tFloor;
            } else if (tanP > 0.001f) {
                float tSky = (WorldBuilder.OUTER_H - EYE_H) / tanP;
                if (tSky > 0.1f && tSky < maxT) maxT = tSky;
            }

            Enemy bestE = null;
            float bestT = maxT;
            float bestHitY = EYE_H;
            for (int j = 0; j < enemies.size(); j++) {
                Enemy e = enemies.get(j);
                if (e.dead) continue;
                float ex = e.x - posX, ez = e.y - posY;
                float t = ex * rdx + ez * rdz;
                if (t < 0.18f || t > bestT) continue;
                float perp = Math.abs(ex * rdz - ez * rdx);
                if (perp < e.radius * 1.18f) {
                    float hy = EYE_H + t * tanP;
                    float topH = 1.76f * e.scale;
                    if (hy >= 0.0f && hy <= topH) {
                        bestE = e;
                        bestT = t;
                        bestHitY = hy;
                    }
                }
            }

            float endX = posX + rdx * bestT;
            float endY = EYE_H + bestT * tanP;
            float endZ = posY + rdz * bestT;
            if (i == 0 || w == 1 && (i & 1) == 0) {
                spawnTracer(muzX, muzY, muzZ, endX, endY, endZ, 1.0f, 0.90f, 0.45f);
            }

            if (bestE != null) {
                boolean headshot = bestHitY >= 1.38f * bestE.scale;
                float dmg = WDMG[w] * (headshot ? 1.75f : 1.0f);
                if (w == 1) dmg *= Math.max(0.38f, 1f - bestT / 11f);
                bestE.hp -= dmg;
                bestE.hurtT = 0.15f;
                hitAny = true;
                if (headshot) critAny = true;

                if (bestE.type == 2 && !headshot) {
                    // Armor sparks on Juggernaut torso!
                    spawnParticles3D(endX, bestHitY, endZ, 1.0f, 0.78f, 0.25f, 5, 2.4f);
                } else {
                    spawnParticles3D(endX, bestHitY, endZ, 0.82f, 0.10f, 0.10f, headshot ? 10 : 6, 2.0f);
                }
                if (bestE.hp <= 0f && !bestE.dead) {
                    killEnemy(bestE, headshot);
                }
            } else if (bestT < 40f) {
                // Wall / floor impact sparks + dust chips!
                spawnParticles3D(endX - rdx * 0.05f, clamp(endY, 0.05f, 4.2f), endZ - rdz * 0.05f,
                        1.0f, 0.82f, 0.42f, w == 1 ? 2 : 4, 2.2f);
            }
        }

        if (hitAny) {
            hitMarker = 0.16f;
            critMarker = critAny;
            sound.play(SoundEngine.HIT);
        }
        if (ammo[w] == 0 && w != 0) {
            weapon = 0;
        }
    }

    private void killEnemy(Enemy e, boolean headshot) {
        e.dead = true;
        e.deadT = 0f;
        e.fallBack = rnd.nextBoolean();
        kills++;
        int bonus = headshot ? (e.score / 2) : 0;
        if (headshot) headshots++;
        score += e.score + bonus;
        String tag = e.type == 2 ? "JUGGERNAUT DOWN" : (e.type == 1 ? "SOLDIER ELIMINATED" : "RAIDER ELIMINATED");
        if (headshot) tag = "HEADSHOT! +" + (e.score + bonus);
        else tag = tag + " +" + e.score;
        setKillFeed(tag);
        sound.play(SoundEngine.DIE);
        spawnParticles3D(e.x, 1.15f * e.scale, e.y, 0.80f, 0.08f, 0.08f, 14, 2.6f);

        float chance = e.type == 2 ? 0.92f : 0.25f;
        if (rnd.nextFloat() < chance) {
            Pick pk = new Pick();
            pk.type = rnd.nextFloat() < 0.45f ? 0 : 1;
            pk.x = e.x;
            pk.y = e.y;
            pk.active = true;
            pk.temp = true;
            pk.life = 26f;
            picks.add(pk);
        }
    }

    public void spawnParticles3D(float x, float y, float z, float r, float g, float b, int count, float spd) {
        for (int i = 0; i < count; i++) {
            if (particles.size() > 140) particles.remove(0);
            Particle pt = new Particle();
            pt.x = x; pt.y = y; pt.z = z;
            float a = rnd.nextFloat() * 6.283f;
            float sp = (0.3f + rnd.nextFloat() * 0.7f) * spd;
            pt.vx = (float) Math.cos(a) * sp;
            pt.vz = (float) Math.sin(a) * sp;
            pt.vy = 0.6f + rnd.nextFloat() * 2.2f;
            pt.life = 0.35f + rnd.nextFloat() * 0.45f;
            pt.maxLife = pt.life;
            pt.r = r; pt.g = g; pt.b = b;
            pt.size = 0.032f + rnd.nextFloat() * 0.042f;
            particles.add(pt);
        }
    }

    private void spawnTracer(float x0, float y0, float z0, float x1, float y1, float z1,
                             float r, float g, float b) {
        if (tracers.size() > 24) tracers.remove(0);
        Tracer tr = new Tracer();
        tr.x0 = x0; tr.y0 = y0; tr.z0 = z0;
        tr.x1 = x1; tr.y1 = y1; tr.z1 = z1;
        tr.life = 0.065f;
        tr.maxLife = 0.065f;
        tr.r = r; tr.g = g; tr.b = b;
        tracers.add(tr);
    }

    private void spawnShell() {
        if (shells.size() > 24) shells.remove(0);
        Shell sh = new Shell();
        float rightX = -dirY, rightZ = dirX;
        sh.x = posX + dirX * 0.38f + rightX * 0.24f;
        sh.y = EYE_H - 0.14f;
        sh.z = posY + dirY * 0.38f + rightZ * 0.24f;
        float ej = 1.3f + rnd.nextFloat() * 0.7f;
        sh.vx = rightX * ej + dirX * (rnd.nextFloat() - 0.3f);
        sh.vz = rightZ * ej + dirY * (rnd.nextFloat() - 0.3f);
        sh.vy = 1.6f + rnd.nextFloat() * 0.8f;
        sh.rot = rnd.nextFloat() * 360f;
        sh.vrot = 520f + rnd.nextFloat() * 400f;
        sh.life = 0.9f;
        shells.add(sh);
    }

    private void updateVfx(float dt) {
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle pt = particles.get(i);
            pt.life -= dt;
            if (pt.life <= 0f) {
                particles.remove(i);
                continue;
            }
            pt.vy -= 9.2f * dt;
            pt.x += pt.vx * dt;
            pt.y += pt.vy * dt;
            pt.z += pt.vz * dt;
            if (pt.y < 0.03f) {
                pt.y = 0.03f;
                pt.vy = -pt.vy * 0.3f;
                pt.vx *= 0.7f;
                pt.vz *= 0.7f;
            }
        }
        for (int i = tracers.size() - 1; i >= 0; i--) {
            Tracer tr = tracers.get(i);
            tr.life -= dt;
            if (tr.life <= 0f) tracers.remove(i);
        }
        for (int i = shells.size() - 1; i >= 0; i--) {
            Shell sh = shells.get(i);
            sh.life -= dt;
            if (sh.life <= 0f) {
                shells.remove(i);
                continue;
            }
            sh.vy -= 9.8f * dt;
            sh.x += sh.vx * dt;
            sh.y += sh.vy * dt;
            sh.z += sh.vz * dt;
            sh.rot += sh.vrot * dt;
            if (sh.y < 0.02f) {
                sh.y = 0.02f;
                sh.vy = -sh.vy * 0.42f;
                sh.vx *= 0.65f;
                sh.vz *= 0.65f;
            }
        }
    }
}
