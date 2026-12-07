package com.godex.gxfps;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.HandlerThread;

import java.util.Random;

/**
 * GX DeadZone v6 Studio Audio Engine.
 *  - SoundPool for 44.1 kHz stereo Vorbis SFX (guns, surface footsteps, UI, BR events, loops).
 *  - Two MediaPlayers on a dedicated audio thread for per-screen BGM with smooth crossfades:
 *    splash intro -> loading -> lobby -> battle -> Bravo Win / Oops.
 * Resources are looked up by name so missing optional sounds never break the build.
 */
public class SoundEngine {

    public static final int FS_GRASS = 0, FS_CONCRETE = 1, FS_WOOD = 2;

    private final Context ctx;
    private SoundPool pool;
    private boolean ready = false;
    private boolean muted = false;
    private final Random rng = new Random();

    private final int[] sfxGun = new int[5];
    private int sfxReload, sfxHit, sfxHeadshot, sfxHurt, sfxHeal, sfxStepGrassOld, sfxStepHardOld;
    private final int[][] sfxFs = new int[3][5];
    private int sfxPlane, sfxWind, sfxChute, sfxShield, sfxUiClick, sfxUiConfirm, sfxUiBack, sfxUiSwitch, sfxUiOpen;
    private int sfxTrainHorn, sfxTrainLoop, trainStream;   // v10.2 Vande Bharat
    private int sfxRoar, sfxRoar2, sfxCoin, sfxPin, sfxBounce, sfxCreak, sfxBell, sfxSmoke;
    private int sfxScope, sfxCrate, sfxAirdropLand, sfxProne, sfxLand, sfxExplode, sfxKill, sfxLevelUp, sfxTick, sfxZoneWarn;
    private int planeStream, windStream;

    // ---- BGM
    private HandlerThread audioThread;
    private Handler audio;
    private MediaPlayer cur, old;
    private String curName = "";
    private float curVol = 0f, oldVol = 0f, targetVol = 0.42f;
    private boolean paused = false;
    private float userMusicVol = 1f, userSfxVol = 1f;

    public SoundEngine(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            pool = new SoundPool.Builder().setMaxStreams(20).setAudioAttributes(attrs).build();
            sfxGun[0] = load("sfx_pistol");
            sfxGun[1] = load("sfx_shotgun");
            sfxGun[2] = load("sfx_mp40");
            sfxGun[3] = load("sfx_scar");
            sfxGun[4] = load("sfx_awm");
            sfxReload = load("sfx_reload");
            sfxHit = load("sfx_hit");
            sfxHeadshot = load("sfx_headshot");
            sfxHurt = load("sfx_hurt");
            sfxHeal = load("sfx_heal");
            sfxStepGrassOld = load("sfx_step_grass");
            sfxStepHardOld = load("sfx_step_hard");
            String[] fsn = {"grass", "conc", "wood"};
            for (int s = 0; s < 3; s++) for (int i = 0; i < 5; i++) sfxFs[s][i] = load("sfx_fs_" + fsn[s] + i);
            sfxPlane = load("sfx_plane_loop");
            sfxWind = load("sfx_wind_loop");
            sfxChute = load("sfx_chute_open");
            sfxShield = load("sfx_shield_rise");
            sfxUiClick = load("sfx_ui_click");
            sfxUiConfirm = load("sfx_ui_confirm");
            sfxUiBack = load("sfx_ui_back");
            sfxUiSwitch = load("sfx_ui_switch");
            sfxUiOpen = load("sfx_ui_open");
            sfxScope = load("sfx_scope");
            sfxCrate = load("sfx_crate_open");
            sfxAirdropLand = load("sfx_airdrop_land");
            sfxProne = load("sfx_prone");
            sfxLand = load("sfx_land");
            sfxExplode = load("sfx_explode");
            sfxKill = load("sfx_kill");
            sfxLevelUp = load("sfx_levelup");
            sfxTick = load("sfx_tick");
            sfxZoneWarn = load("sfx_zone_warn");
            sfxRoar = load("sfx_roar"); sfxRoar2 = load("sfx_roar2");
            sfxTrainHorn = load("sfx_train_horn"); sfxTrainLoop = load("sfx_train_loop");
            sfxCoin = load("sfx_coin"); sfxPin = load("sfx_pin"); sfxBounce = load("sfx_bounce");
            sfxCreak = load("sfx_creak"); sfxBell = load("sfx_bell"); sfxSmoke = load("sfx_smoke");
            ready = true;
        } catch (Throwable ignored) {
        }
        audioThread = new HandlerThread("gx-audio");
        audioThread.start();
        audio = new Handler(audioThread.getLooper());
        audio.post(fadeTick);
    }

    private int load(String name) {
        int res = ctx.getResources().getIdentifier(name, "raw", ctx.getPackageName());
        if (res == 0 || pool == null) return 0;
        return pool.load(ctx, res, 1);
    }

    private int play(int id, float l, float r, float rate) {
        return play(id, l, r, rate, 0);
    }

    private int play(int id, float l, float r, float rate, int loop) {
        if (!ready || muted || pool == null || id == 0) return 0;
        return pool.play(id, clamp(l * userSfxVol, 0f, 1f), clamp(r * userSfxVol, 0f, 1f), 1, loop, clamp(rate, 0.6f, 1.6f));
    }

    // ================================================================ COMBAT
    public void playGunshot(int w) {
        play(sfxGun[Math.max(0, Math.min(4, w))], 0.92f, 0.92f, 0.97f + rng.nextFloat() * 0.06f);
    }

    public void playSpatialGunshot(int w, float dist, float pan) {
        if (dist > 260f) return;
        int id = sfxGun[Math.max(0, Math.min(4, w))];
        // long-range shots: quieter + lower pitch (distant crack like BGMI)
        float atten = dist < 48f ? 1f - dist / 60f : 0.2f * (1f - (dist - 48f) / 212f);
        atten = Math.max(0.03f, atten);
        atten = atten * atten * 0.75f + 0.02f;
        float p = clamp(pan, -0.9f, 0.9f);
        float l = atten * (p <= 0f ? 1f : 1f - p * 0.8f), r = atten * (p >= 0f ? 1f : 1f + p * 0.8f);
        play(id, l, r, (dist > 60f ? 0.84f : 0.95f) + rng.nextFloat() * 0.06f);
    }

    public void playReload() { play(sfxReload, 0.8f, 0.8f, 1f); }
    public void playHit() { play(sfxHit, 0.78f, 0.78f, 0.98f + rng.nextFloat() * 0.06f); }
    public void playHeadshot() { play(sfxHeadshot, 0.96f, 0.96f, 1f); }
    public void playHurt() { play(sfxHurt, 0.85f, 0.85f, 0.96f + rng.nextFloat() * 0.08f); }
    public void playPickup() { play(sfxHeal, 0.72f, 0.72f, 1.02f); }
    public void playKill() { play(sfxKill != 0 ? sfxKill : sfxHeadshot, 0.85f, 0.85f, 1f); }
    // ---- v7
    public void playRoar(float dist) {
        float v = Math.max(0.15f, 1f - dist / 320f);
        play(rng.nextBoolean() ? sfxRoar : sfxRoar2, v, v, 0.82f + rng.nextFloat() * 0.18f);
    }
    public void playCoin() { play(sfxCoin, 0.8f, 0.8f, 1f + rng.nextFloat() * 0.1f); }
    public void playPin() { play(sfxPin, 0.8f, 0.8f, 1.1f); }
    public void playBounce(float dist) { float v = Math.max(0.05f, 0.6f - dist / 80f); play(sfxBounce, v, v, 0.9f + rng.nextFloat() * 0.2f); }
    public void playCreak() { play(sfxCreak, 0.8f, 0.8f, 0.9f); }
    public void playBell(float rate) { play(sfxBell, 0.8f, 0.8f, rate); }
    public void playSmoke(float dist) { float v = Math.max(0.05f, 0.8f - dist / 90f); play(sfxSmoke, v, v, 1f); }

    public void playExplosion(float dist) {
        float v = Math.max(0.08f, 1f - dist / 220f);
        play(sfxExplode, v, v, 0.95f + rng.nextFloat() * 0.1f);
    }

    /** Surface-aware footsteps (5 variations each). */
    public void playFootstep(int surface, boolean sprinting) {
        int s = Math.max(0, Math.min(2, surface));
        int id = sfxFs[s][rng.nextInt(5)];
        if (id == 0) id = s == FS_GRASS ? sfxStepGrassOld : sfxStepHardOld;
        float v = sprinting ? 0.46f : 0.30f;
        play(id, v, v, (sprinting ? 1.06f : 0.96f) + rng.nextFloat() * 0.08f);
    }

    public void playFootstep(boolean hard, boolean sprinting) { playFootstep(hard ? FS_CONCRETE : FS_GRASS, sprinting); }

    public void playJump() { play(sfxFs[FS_GRASS][0] != 0 ? sfxFs[FS_GRASS][0] : sfxStepHardOld, 0.5f, 0.5f, 0.85f); }
    public void playLand() { play(sfxLand != 0 ? sfxLand : sfxStepHardOld, 0.7f, 0.7f, 1f); }
    public void playProne() { play(sfxProne, 0.6f, 0.6f, 1f); }
    public void playScope() { play(sfxScope, 0.55f, 0.55f, 1.05f); }

    /** Shield wall erupting out of the ground. */
    public void playShieldRise() { play(sfxShield, 1f, 1f, 0.95f + rng.nextFloat() * 0.08f); }
    public void playGloo() { playShieldRise(); }

    // ================================================================ v10.2 TRAIN
    /** Two-tone air horn of the Vande Bharat, attenuated by distance and panned toward the train. */
    public void playTrainHorn(float dist, float pan) {
        if (dist > 420f) return;
        float a = dist < 40f ? 1f : Math.max(0.08f, 1f - (dist - 40f) / 380f);
        float p = clamp(pan, -0.85f, 0.85f);
        play(sfxTrainHorn, a * (p <= 0f ? 1f : 1f - p * 0.7f), a * (p >= 0f ? 1f : 1f + p * 0.7f), dist > 200f ? 0.94f : 1f);
    }

    /** Rolling-stock rumble: vol 0 stops it. */
    public void setTrainRumble(float vol, float pan, float rate) {
        if (pool == null || !ready) return;
        if (vol <= 0.01f || muted) {
            if (trainStream != 0) { pool.stop(trainStream); trainStream = 0; }
            return;
        }
        if (trainStream == 0) trainStream = play(sfxTrainLoop, 0f, 0f, 1f, -1);
        if (trainStream == 0) return;
        float p = clamp(pan, -0.8f, 0.8f), v = clamp(vol, 0f, 1f) * userSfxVol;
        pool.setVolume(trainStream, v * (p <= 0f ? 1f : 1f - p * 0.6f), v * (p >= 0f ? 1f : 1f + p * 0.6f));
        pool.setRate(trainStream, clamp(rate, 0.7f, 1.3f));
    }

    // ================================================================ BATTLE ROYALE
    public void startPlaneLoop() {
        if (planeStream == 0) planeStream = play(sfxPlane, 0.55f, 0.55f, 1f, -1);
    }

    public void stopPlaneLoop() {
        if (planeStream != 0 && pool != null) pool.stop(planeStream);
        planeStream = 0;
    }

    public void setPlaneVolume(float v) {
        if (planeStream != 0 && pool != null) pool.setVolume(planeStream, v * userSfxVol, v * userSfxVol);
    }

    public void startWind() {
        stopPlaneLoop();
        if (windStream == 0) windStream = play(sfxWind, 0.65f, 0.65f, 1f, -1);
    }

    public void setWind(float v, float rate) {
        if (windStream != 0 && pool != null) {
            pool.setVolume(windStream, v * userSfxVol, v * userSfxVol);
            pool.setRate(windStream, clamp(rate, 0.6f, 1.5f));
        }
    }

    public void stopWind() {
        if (windStream != 0 && pool != null) pool.stop(windStream);
        windStream = 0;
    }

    public void playChuteOpen() { play(sfxChute, 0.95f, 0.95f, 1f); setWind(0.25f, 0.8f); }
    public void playZoneWarn() { play(sfxZoneWarn, 0.7f, 0.7f, 1f); }
    public void playAirdropLand() { play(sfxAirdropLand, 0.85f, 0.85f, 1f); }
    public void playCrateOpen() { play(sfxCrate, 0.85f, 0.85f, 1f); }
    public void playTick() { play(sfxTick, 0.5f, 0.5f, 1f); }

    // ================================================================ UI
    public void uiClick() { play(sfxUiClick, 0.6f, 0.6f, 1f); }
    public void uiConfirm() { play(sfxUiConfirm, 0.75f, 0.75f, 1f); }
    public void uiBack() { play(sfxUiBack, 0.6f, 0.6f, 1f); }
    public void uiSwitch() { play(sfxUiSwitch, 0.6f, 0.6f, 1f); }
    public void uiOpen() { play(sfxUiOpen, 0.6f, 0.6f, 1f); }

    /** Bravo Win: fanfare SFX + victory music. */
    public void playVictory() {
        stopWind(); stopPlaneLoop(); setTrainRumble(0f, 0f, 1f);
        play(sfxLevelUp, 0.95f, 0.95f, 1f);
        playMusic("bgm_victory", false, 0.6f);
    }

    /** Oops: defeat sting. */
    public void playDefeat() {
        stopWind(); stopPlaneLoop(); setTrainRumble(0f, 0f, 1f);
        playMusic("bgm_defeat", false, 0.55f);
    }

    // ================================================================ BGM (crossfaded, per screen)
    public void playScreenMusic(int screen) {
        switch (screen) {
            case GameState.SCREEN_SPLASH: playMusic("bgm_intro", false, 0.6f); break;
            case GameState.SCREEN_LOADING: playMusic("bgm_loading", true, 0.5f); break;
            case GameState.SCREEN_PLAYING: playMusic(rng.nextBoolean() ? "bgm_battle" : "bgm_battle2", true, 0.13f); break;
            case GameState.SCREEN_VICTORY: playMusic("bgm_victory", false, 0.6f); break;
            case GameState.SCREEN_GAMEOVER: playMusic("bgm_defeat", false, 0.55f); break;
            default: playMusic("bgm_menu", true, 0.45f); break;
        }
    }

    public void playMusic(final String name, final boolean loop, final float vol) {
        if (audio == null) return;
        audio.post(new Runnable() {
            @Override public void run() {
                if (name.equals(curName) && cur != null) { targetVol = vol; return; }
                int res = ctx.getResources().getIdentifier(name, "raw", ctx.getPackageName());
                if (res == 0) return;
                releaseOld();
                old = cur; oldVol = curVol;
                try {
                    cur = MediaPlayer.create(ctx, res);
                } catch (Throwable t) { cur = null; }
                curName = name;
                curVol = 0f;
                targetVol = vol;
                if (cur != null) {
                    cur.setLooping(loop);
                    cur.setVolume(0f, 0f);
                    if (!paused) cur.start();
                }
            }
        });
    }

    private final Runnable fadeTick = new Runnable() {
        @Override public void run() {
            try {
                float tv = muted ? 0f : targetVol * userMusicVol;
                curVol += (tv - curVol) * 0.12f;
                if (cur != null) cur.setVolume(curVol, curVol);
                if (old != null) {
                    oldVol *= 0.86f;
                    old.setVolume(oldVol, oldVol);
                    if (oldVol < 0.01f) releaseOld();
                }
            } catch (Throwable ignored) {}
            if (audio != null) audio.postDelayed(this, 40);
        }
    };

    private void releaseOld() {
        if (old != null) {
            try { old.stop(); old.release(); } catch (Throwable ignored) {}
            old = null;
        }
    }

    // ================================================================ settings / lifecycle
    public void setVolumes(float music, float sfx) { userMusicVol = music; userSfxVol = sfx; }
    public void setMatchActive(boolean active) { if (active) playScreenMusic(GameState.SCREEN_PLAYING); }
    public void setEnabled(boolean on) { if (on == muted) toggleMute(); }
    public boolean isEnabled() { return !muted; }
    public void toggleMute() { muted = !muted; if (muted) { stopWind(); stopPlaneLoop(); } }
    public boolean isMuted() { return muted; }

    public void onPause() {
        paused = true;
        if (pool != null) pool.autoPause();
        if (audio != null) audio.post(new Runnable() {
            @Override public void run() {
                try { if (cur != null && cur.isPlaying()) cur.pause(); } catch (Throwable ignored) {}
                releaseOld();
            }
        });
    }

    public void onResume() {
        paused = false;
        if (pool != null) pool.autoResume();
        if (audio != null) audio.post(new Runnable() {
            @Override public void run() {
                try { if (cur != null && !cur.isPlaying()) cur.start(); } catch (Throwable ignored) {}
            }
        });
    }

    public void shutdown() {
        if (audio != null) {
            audio.post(new Runnable() {
                @Override public void run() {
                    releaseOld();
                    if (cur != null) { try { cur.stop(); cur.release(); } catch (Throwable ignored) {} cur = null; }
                }
            });
            audioThread.quitSafely();
            audio = null;
        }
        if (pool != null) {
            try { pool.release(); } catch (Throwable ignored) {}
            pool = null;
        }
        ready = false;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
