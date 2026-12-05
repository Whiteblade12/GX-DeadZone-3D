package com.godex.gxfps;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;

import java.util.Random;

/**
 * GX DeadZone v5.0 Studio Audio Engine.
 * Hardware-accelerated SoundPool (44.1 kHz stereo Vorbis .ogg SFX) + MediaPlayer BGM.
 */
public class SoundEngine {

    private SoundPool pool;
    private MediaPlayer bgm;
    private final int[] sfxGun = new int[5];
    private int sfxReload;
    private int sfxHit;
    private int sfxHeadshot;
    private int sfxStepGrass;
    private int sfxStepHard;
    private int sfxGloo;
    private int sfxHurt;
    private int sfxHeal;
    private int sfxBooyah;

    private boolean ready = false;
    private boolean muted = false;
    private boolean inMatch = false;
    private final Random rng = new Random();

    public SoundEngine(Context ctx) {
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            pool = new SoundPool.Builder()
                    .setMaxStreams(14)
                    .setAudioAttributes(attrs)
                    .build();

            sfxGun[0]    = pool.load(ctx, R.raw.sfx_pistol, 1);
            sfxGun[1]    = pool.load(ctx, R.raw.sfx_shotgun, 1);
            sfxGun[2]    = pool.load(ctx, R.raw.sfx_mp40, 1);
            sfxGun[3]    = pool.load(ctx, R.raw.sfx_scar, 1);
            sfxGun[4]    = pool.load(ctx, R.raw.sfx_awm, 1);
            sfxReload    = pool.load(ctx, R.raw.sfx_reload, 1);
            sfxHit       = pool.load(ctx, R.raw.sfx_hit, 1);
            sfxHeadshot  = pool.load(ctx, R.raw.sfx_headshot, 1);
            sfxStepGrass = pool.load(ctx, R.raw.sfx_step_grass, 1);
            sfxStepHard  = pool.load(ctx, R.raw.sfx_step_hard, 1);
            sfxGloo      = pool.load(ctx, R.raw.sfx_gloo, 1);
            sfxHurt      = pool.load(ctx, R.raw.sfx_hurt, 1);
            sfxHeal      = pool.load(ctx, R.raw.sfx_heal, 1);
            sfxBooyah    = pool.load(ctx, R.raw.sfx_booyah, 1);
            ready = true;

            bgm = MediaPlayer.create(ctx, R.raw.bgm_theme);
            if (bgm != null) {
                bgm.setLooping(true);
                bgm.setVolume(0.36f, 0.36f);
                bgm.start();
            }
        } catch (Throwable ignored) {
        }
    }

    private void play(int soundId, float volL, float volR, float rate) {
        if (!ready || muted || pool == null || soundId == 0) return;
        pool.play(soundId, clamp(volL, 0f, 1f), clamp(volR, 0f, 1f), 1, 0, clamp(rate, 0.75f, 1.35f));
    }

    public void playGunshot(int weaponId) {
        int id = sfxGun[Math.max(0, Math.min(4, weaponId))];
        float pitch = 0.97f + rng.nextFloat() * 0.06f;
        play(id, 0.92f, 0.92f, pitch);
    }

    public void playSpatialGunshot(int weaponId, float distMeters, float panLR) {
        if (distMeters > 48f) return;
        int id = sfxGun[Math.max(0, Math.min(4, weaponId))];
        float atten = Math.max(0.08f, 1.0f - (distMeters / 48.0f));
        atten = atten * atten * 0.72f;
        float pan = clamp(panLR, -0.85f, 0.85f);
        float volL = atten * (pan <= 0f ? 1.0f : (1.0f - pan * 0.75f));
        float volR = atten * (pan >= 0f ? 1.0f : (1.0f + pan * 0.75f));
        play(id, volL, volR, 0.94f + rng.nextFloat() * 0.08f);
    }

    public void playReload() {
        play(sfxReload, 0.80f, 0.80f, 1.0f);
    }

    public void playHit() {
        play(sfxHit, 0.78f, 0.78f, 0.98f + rng.nextFloat() * 0.06f);
    }

    public void playHeadshot() {
        play(sfxHeadshot, 0.96f, 0.96f, 1.0f);
    }

    public void playFootstep(boolean hardFloor, boolean sprinting) {
        int id = hardFloor ? sfxStepHard : sfxStepGrass;
        float v = sprinting ? 0.44f : 0.28f;
        play(id, v, v, (sprinting ? 1.08f : 0.95f) + rng.nextFloat() * 0.08f);
    }

    public void playGlooDeploy() {
        play(sfxGloo, 0.88f, 0.88f, 1.0f);
    }

    public void playHurt() {
        play(sfxHurt, 0.85f, 0.85f, 0.96f + rng.nextFloat() * 0.08f);
    }

    public void playPickup() {
        play(sfxHeal, 0.72f, 0.72f, 1.02f);
    }

    public void playWaveClear() {
        play(sfxBooyah, 0.95f, 0.95f, 1.0f);
    }

    // ---- v4 GameState-compatible API ----
    public void playWeapon(int w) { playGunshot(w); }
    public void playGloo() { playGlooDeploy(); }
    public void playJump() { play(sfxStepHard, 0.50f, 0.50f, 0.82f); }
    public void playBooyah() { playWaveClear(); }
    public void setEnabled(boolean on) { if (on == muted) toggleMute(); }
    public boolean isEnabled() { return !muted; }

    public void setMatchActive(boolean active) {
        inMatch = active;
        updateBgmVolume();
    }

    public void toggleMute() {
        muted = !muted;
        updateBgmVolume();
    }

    public boolean isMuted() {
        return muted;
    }

    private void updateBgmVolume() {
        if (bgm == null) return;
        try {
            if (muted) {
                bgm.setVolume(0f, 0f);
            } else {
                float v = inMatch ? 0.10f : 0.36f;
                bgm.setVolume(v, v);
            }
        } catch (Throwable ignored) {
        }
    }

    public void onPause() {
        if (pool != null) pool.autoPause();
        if (bgm != null) {
            try {
                if (bgm.isPlaying()) bgm.pause();
            } catch (Throwable ignored) {}
        }
    }

    public void onResume() {
        if (pool != null) pool.autoResume();
        if (bgm != null) {
            try {
                if (!bgm.isPlaying()) bgm.start();
                updateBgmVolume();
            } catch (Throwable ignored) {}
        }
    }

    public void shutdown() {
        if (bgm != null) {
            try {
                bgm.stop();
                bgm.release();
            } catch (Throwable ignored) {}
            bgm = null;
        }
        if (pool != null) {
            try {
                pool.release();
            } catch (Throwable ignored) {}
            pool = null;
        }
        ready = false;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
