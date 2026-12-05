package com.godex.gxfps;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import java.util.Random;

/**
 * Procedural Zero-Asset Audio Synthesizer for GX Dead Zone v4.0 (Free Fire Edition).
 */
public class SoundEngine {

    private static final int SR = 22050;
    private volatile boolean enabled = true;
    private short[] uspPcm, shotgunPcm, mp40Pcm, scarPcm, awmPcm;
    private short[] hitPcm, hurtPcm, glooPcm, pickupPcm, reloadPcm, jumpPcm, booyahPcm;

    public SoundEngine() {
        Thread init = new Thread(new Runnable() {
            @Override
            public void run() {
                buildSounds();
            }
        }, "GXAudioInit");
        init.setDaemon(true);
        init.start();
    }

    public void setEnabled(boolean on) { enabled = on; }
    public boolean isEnabled() { return enabled; }

    private void buildSounds() {
        Random r = new Random(4242);
        uspPcm     = makeGun(r, 0.12f, 24f, 640.0, 0.45f);
        shotgunPcm = makeGun(r, 0.28f,  9f, 150.0, 0.96f);
        mp40Pcm    = makeGun(r, 0.09f, 28f, 780.0, 0.55f);
        scarPcm    = makeGun(r, 0.15f, 18f, 440.0, 0.72f);
        awmPcm     = makeGun(r, 0.36f,  7f, 115.0, 1.00f);

        // Crisp Free Fire hitmarker tick
        hitPcm = new short[(int) (SR * 0.055f)];
        for (int i = 0; i < hitPcm.length; i++) {
            float t = i / (float) SR;
            float env = (float) Math.exp(-t * 58f);
            hitPcm[i] = clamp((float) Math.sin(2.0 * Math.PI * 1950.0 * t) * env * 0.55f);
        }

        // Player hurt thud
        hurtPcm = new short[(int) (SR * 0.16f)];
        for (int i = 0; i < hurtPcm.length; i++) {
            float t = i / (float) SR;
            float env = (float) Math.exp(-t * 18f);
            float v = ((float) Math.sin(2.0 * Math.PI * (125.0 - 45.0 * t) * t)
                    + (r.nextFloat() * 2f - 1f) * 0.28f) * env * 0.7f;
            hurtPcm[i] = clamp(v);
        }

        // Gloo Wall icy crystal deploy whoosh!
        glooPcm = new short[(int) (SR * 0.22f)];
        for (int i = 0; i < glooPcm.length; i++) {
            float t = i / (float) SR;
            float env = (float) Math.exp(-t * 11f);
            double freq = 420.0 + t * 2400.0;
            float v = ((float) Math.sin(2.0 * Math.PI * freq * t) * 0.55f
                    + (r.nextFloat() * 2f - 1f) * 0.35f) * env * 0.65f;
            glooPcm[i] = clamp(v);
        }

        // Pickup / Armor equip chime
        pickupPcm = new short[(int) (SR * 0.18f)];
        for (int i = 0; i < pickupPcm.length; i++) {
            float t = i / (float) SR;
            double f = (t < 0.08f) ? 660.0 : 990.0;
            float env = (float) Math.exp(-(t % 0.09f) * 20f);
            pickupPcm[i] = clamp((float) Math.sin(2.0 * Math.PI * f * t) * env * 0.5f);
        }

        // Magazine click-clack reload!
        reloadPcm = new short[(int) (SR * 0.22f)];
        for (int i = 0; i < reloadPcm.length; i++) {
            float t = i / (float) SR;
            float click1 = (t < 0.04f) ? (float) Math.exp(-t * 90f) : 0f;
            float click2 = (t > 0.13f && t < 0.18f) ? (float) Math.exp(-(t - 0.13f) * 85f) : 0f;
            float v = ((r.nextFloat() * 2f - 1f) * 0.5f + (float) Math.sin(2.0 * Math.PI * 920.0 * t) * 0.5f)
                    * (click1 + click2) * 0.7f;
            reloadPcm[i] = clamp(v);
        }

        // Jump whoosh
        jumpPcm = new short[(int) (SR * 0.10f)];
        for (int i = 0; i < jumpPcm.length; i++) {
            float t = i / (float) SR;
            float env = (float) Math.exp(-t * 26f);
            jumpPcm[i] = clamp((float) Math.sin(2.0 * Math.PI * (180.0 + t * 900.0) * t) * env * 0.4f);
        }

        // BOOYAH! Victory Fanfare!
        booyahPcm = new short[(int) (SR * 0.52f)];
        double[] notes = {523.25, 659.25, 783.99, 1046.50};
        for (int i = 0; i < booyahPcm.length; i++) {
            float t = i / (float) SR;
            int idx = Math.min(3, (int) (t / 0.12f));
            float lt = t - idx * 0.12f;
            float env = (float) Math.exp(-lt * 9f);
            booyahPcm[i] = clamp((float) Math.sin(2.0 * Math.PI * notes[idx] * t) * env * 0.55f);
        }
    }

    private short[] makeGun(Random r, float dur, float decay, double punchHz, float noiseMix) {
        int n = (int) (SR * dur);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            float env = (float) Math.exp(-t * decay);
            float noise = (r.nextFloat() * 2f - 1f) * noiseMix;
            float body = (float) Math.sin(2.0 * Math.PI * punchHz * Math.exp(-t * 14.0) * t) * (1f - noiseMix * 0.42f);
            out[i] = clamp((noise + body) * env * 0.90f);
        }
        return out;
    }

    private short clamp(float v) {
        if (v > 1f) v = 1f;
        if (v < -1f) v = -1f;
        return (short) (v * 30500f);
    }

    public void playWeapon(int w) {
        if (w == 0) play(uspPcm);
        else if (w == 1) play(shotgunPcm);
        else if (w == 2) play(mp40Pcm);
        else if (w == 3) play(scarPcm);
        else play(awmPcm);
    }

    public void playHit()    { play(hitPcm); }
    public void playHurt()   { play(hurtPcm); }
    public void playGloo()   { play(glooPcm); }
    public void playPickup() { play(pickupPcm); }
    public void playReload() { play(reloadPcm); }
    public void playJump()   { play(jumpPcm); }
    public void playBooyah() { play(booyahPcm); }

    private void play(final short[] pcm) {
        if (!enabled || pcm == null) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                AudioTrack at = null;
                try {
                    at = new AudioTrack(
                            AudioManager.STREAM_MUSIC, SR,
                            AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            pcm.length * 2, AudioTrack.MODE_STATIC);
                    at.write(pcm, 0, pcm.length);
                    at.play();
                    Thread.sleep((pcm.length * 1000L) / SR + 40L);
                } catch (Throwable ignored) {
                } finally {
                    if (at != null) {
                        try { at.release(); } catch (Throwable ignored) {}
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }
}
