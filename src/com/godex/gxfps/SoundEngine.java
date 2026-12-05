package com.godex.gxfps;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Procedural sound: guns, enemies, pickups and a dark ambient drone. No audio files. */
public class SoundEngine implements Runnable {

    public static final int PISTOL = 0;
    public static final int SHOTGUN = 1;
    public static final int RIFLE = 2;
    public static final int HIT = 3;
    public static final int DIE = 4;
    public static final int HURT = 5;
    public static final int PICKUP = 6;
    public static final int STEP = 7;
    public static final int GROWL = 8;
    public static final int ENEMY_SHOT = 9;
    public static final int CLICK = 10;
    public static final int WAVE = 11;

    private static final int RATE = 22050;
    private static final int VOICES = 14;
    private static final double TWO_PI = 2.0 * Math.PI;

    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;
    private volatile boolean ambient;
    private volatile float intensity;
    private final ConcurrentLinkedQueue<Integer> queue = new ConcurrentLinkedQueue<Integer>();
    private final Random rnd = new Random();

    private final int[] vType = new int[VOICES];
    private final long[] vN = new long[VOICES];
    private final float[] vPh = new float[VOICES];
    private final float[] vLp = new float[VOICES];

    public void start() {
        if (running) {
            return;
        }
        running = true;
        thread = new Thread(this);
        thread.start();
    }

    public void stop() {
        running = false;
        if (thread != null) {
            try {
                thread.join();
            } catch (InterruptedException ignored) {
            }
            thread = null;
        }
    }

    public void play(int type) {
        if (queue.size() < 24) {
            queue.add(type);
        }
    }

    /** Ambient drone on/off and how tense it is (0..1). */
    public void setAmbient(boolean on, float tension) {
        ambient = on;
        intensity = tension;
    }

    @Override
    public void run() {
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) {
            min = 4096;
        }
        try {
            track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 4096), AudioTrack.MODE_STREAM);
            track.play();
        } catch (Exception e) {
            running = false;
            return;
        }
        for (int i = 0; i < VOICES; i++) {
            vType[i] = -1;
        }

        float droneVol = 0f, d1 = 0f, d2 = 0f, d3 = 0f, lp1 = 0f, lp2 = 0f, lfo = 0f;
        long beatN = 0;
        short[] buf = new short[441];

        while (running) {
            Integer ev;
            while ((ev = queue.poll()) != null) {
                int slot = -1;
                for (int i = 0; i < VOICES; i++) {
                    if (vType[i] < 0) {
                        slot = i;
                        break;
                    }
                }
                if (slot < 0) {
                    slot = 0;
                }
                vType[slot] = ev;
                vN[slot] = 0;
                vPh[slot] = 0f;
                vLp[slot] = 0f;
            }

            boolean amb = ambient;
            float tension = intensity;
            for (int i = 0; i < buf.length; i++) {
                float noise = rnd.nextFloat() * 2f - 1f;
                float s = 0f;

                // ---- ambient drone + heartbeat
                droneVol += ((amb ? 1f : 0f) - droneVol) * 0.0003f;
                if (droneVol > 0.001f) {
                    d1 += 55f / RATE;
                    if (d1 >= 1f) d1 -= 1f;
                    d2 += 55.6f / RATE;
                    if (d2 >= 1f) d2 -= 1f;
                    d3 += (82.4f + 4f * (float) Math.sin(lfo)) / RATE;
                    if (d3 >= 1f) d3 -= 1f;
                    lfo += 0.00012f;
                    float raw = (d1 * 2f - 1f) + (d2 * 2f - 1f) * 0.9f + (d3 * 2f - 1f) * 0.4f;
                    lp1 += (raw - lp1) * 0.025f;
                    lp2 += (lp1 - lp2) * 0.05f;
                    s += lp2 * 0.16f * droneVol;
                    float period = RATE * (1.5f - tension * 0.7f);
                    float bt = (beatN % (long) period) / (float) RATE;
                    if (bt < 0.18f) {
                        s += (float) Math.sin(TWO_PI * (62f - 100f * bt) * bt) * 0.18f * (1f - bt / 0.18f)
                                * droneVol * (0.5f + tension);
                    }
                    beatN++;
                }

                // ---- effects
                for (int v = 0; v < VOICES; v++) {
                    int type = vType[v];
                    if (type < 0) {
                        continue;
                    }
                    float t = vN[v] / (float) RATE;
                    float out = 0f;
                    boolean done = false;
                    switch (type) {
                        case PISTOL: {
                            if (t > 0.25f) {
                                done = true;
                                break;
                            }
                            vLp[v] += (noise - vLp[v]) * 0.55f;
                            vPh[v] += (170f - 400f * t) / RATE;
                            out = (vLp[v] * (float) Math.exp(-t * 26f) * 0.9f
                                    + (float) Math.sin(TWO_PI * vPh[v]) * (float) Math.exp(-t * 18f) * 0.8f) * 0.42f;
                            break;
                        }
                        case SHOTGUN: {
                            if (t > 0.7f) {
                                done = true;
                                break;
                            }
                            vLp[v] += (noise - vLp[v]) * 0.30f;
                            vPh[v] += Math.max(25f, 110f - 140f * t) / RATE;
                            out = (vLp[v] * (float) Math.exp(-t * 8f) * 1.3f
                                    + (float) Math.sin(TWO_PI * vPh[v]) * (float) Math.exp(-t * 9f)) * 0.55f;
                            break;
                        }
                        case RIFLE: {
                            if (t > 0.16f) {
                                done = true;
                                break;
                            }
                            vLp[v] += (noise - vLp[v]) * 0.6f;
                            vPh[v] += (210f - 600f * t) / RATE;
                            out = (vLp[v] * (float) Math.exp(-t * 34f) * 0.9f
                                    + (float) Math.sin(TWO_PI * vPh[v]) * (float) Math.exp(-t * 28f)) * 0.36f;
                            break;
                        }
                        case HIT: {
                            if (t > 0.12f) {
                                done = true;
                                break;
                            }
                            vPh[v] += (130f - 300f * t) / RATE;
                            float saw = (vPh[v] % 1f) * 2f - 1f;
                            out = (saw * 0.6f + noise * 0.4f) * 0.22f * (1f - t / 0.12f);
                            break;
                        }
                        case DIE: {
                            if (t > 0.8f) {
                                done = true;
                                break;
                            }
                            vPh[v] += Math.max(35f, 150f - 130f * t) / RATE;
                            float saw = (vPh[v] % 1f) * 2f - 1f;
                            vLp[v] += (noise - vLp[v]) * 0.2f;
                            out = (saw * 0.7f + vLp[v] * 0.5f) * 0.26f * (1f - t / 0.8f);
                            break;
                        }
                        case HURT: {
                            if (t > 0.3f) {
                                done = true;
                                break;
                            }
                            vPh[v] += (230f - 360f * t) / RATE;
                            vLp[v] += (noise - vLp[v]) * 0.3f;
                            out = ((float) Math.sin(TWO_PI * vPh[v]) * 0.6f + vLp[v] * 0.6f) * 0.3f * (1f - t / 0.3f);
                            break;
                        }
                        case PICKUP: {
                            if (t > 0.34f) {
                                done = true;
                                break;
                            }
                            float f = t < 0.09f ? 660f : (t < 0.18f ? 880f : 1100f);
                            vPh[v] += f / RATE;
                            out = (float) Math.sin(TWO_PI * vPh[v]) * 0.16f * (1f - t / 0.34f);
                            break;
                        }
                        case STEP: {
                            if (t > 0.09f) {
                                done = true;
                                break;
                            }
                            vLp[v] += (noise - vLp[v]) * 0.12f;
                            out = vLp[v] * 0.28f * (1f - t / 0.09f);
                            break;
                        }
                        case GROWL: {
                            if (t > 1.0f) {
                                done = true;
                                break;
                            }
                            vPh[v] += (62f - 18f * t + 6f * (float) Math.sin(t * 40f)) / RATE;
                            float saw = (vPh[v] % 1f) * 2f - 1f;
                            vLp[v] += (saw - vLp[v]) * 0.12f;
                            float env = (float) Math.sin(Math.PI * Math.min(1f, t));
                            out = vLp[v] * 0.30f * env;
                            break;
                        }
                        case ENEMY_SHOT: {
                            if (t > 0.22f) {
                                done = true;
                                break;
                            }
                            vLp[v] += (noise - vLp[v]) * 0.4f;
                            vPh[v] += (260f - 500f * t) / RATE;
                            out = (vLp[v] * (float) Math.exp(-t * 20f)
                                    + (float) Math.sin(TWO_PI * vPh[v]) * (float) Math.exp(-t * 16f) * 0.6f) * 0.22f;
                            break;
                        }
                        case CLICK: {
                            if (t > 0.05f) {
                                done = true;
                                break;
                            }
                            vPh[v] += 1500f / RATE;
                            out = (vPh[v] % 1f < 0.5f ? 1f : -1f) * 0.08f * (1f - t / 0.05f);
                            break;
                        }
                        case WAVE: {
                            if (t > 1.3f) {
                                done = true;
                                break;
                            }
                            vPh[v] += 110f / RATE;
                            vLp[v] += 165f / RATE;
                            float a = (vPh[v] % 1f) * 2f - 1f;
                            float b = (vLp[v] % 1f) * 2f - 1f;
                            float env = (float) Math.sin(Math.PI * Math.min(1f, t / 1.3f));
                            out = (a + b) * 0.09f * env;
                            break;
                        }
                        default:
                            done = true;
                            break;
                    }
                    if (done) {
                        vType[v] = -1;
                    } else {
                        s += out;
                        vN[v]++;
                    }
                }

                if (s > 0.95f) s = 0.95f;
                if (s < -0.95f) s = -0.95f;
                buf[i] = (short) (s * 32767f);
            }

            try {
                track.write(buf, 0, buf.length);
            } catch (Exception e) {
                break;
            }
        }

        try {
            track.stop();
            track.release();
        } catch (Exception ignored) {
        }
    }
}
