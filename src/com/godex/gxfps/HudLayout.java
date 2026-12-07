package com.godex.gxfps;

import android.content.SharedPreferences;

/** v6 customizable HUD: every combat control has a normalized position + scale, stored in prefs. */
public final class HudLayout {

    public static final int JOY = 0, FIRE_R = 1, FIRE_L = 2, SCOPE = 3, JUMP = 4, CROUCH = 5, PRONE = 6,
            RUN = 7, SHIELD = 8, HEAL = 9, RELOAD = 10, GRENADE = 11, SKILL = 12, COUNT = 13;

    public static final String[] NAMES = {"Joystick", "Fire (R)", "Fire (L)", "Scope", "Jump", "Crouch", "Prone",
            "Sprint", "Shield Wall", "Heal", "Reload", "Grenade", "Hero Skill"};

    /** default x, y (fraction of width/height) and radius (fraction of min(w,h)). */
    private static final float[][] DEF = {
            {0.145f, 0.745f, 0.125f},  // JOY
            {0.845f, 0.715f, 0.098f},  // FIRE_R
            {0.205f, 0.420f, 0.056f},  // FIRE_L
            {0.925f, 0.440f, 0.056f},  // SCOPE
            {0.940f, 0.640f, 0.056f},  // JUMP
            {0.735f, 0.885f, 0.052f},  // CROUCH
            {0.668f, 0.760f, 0.048f},  // PRONE
            {0.078f, 0.470f, 0.052f},  // RUN
            {0.305f, 0.690f, 0.062f},  // SHIELD
            {0.330f, 0.890f, 0.050f},  // HEAL
            {0.740f, 0.560f, 0.046f},  // RELOAD
            {0.600f, 0.790f, 0.050f},  // GRENADE (v7)
            {0.612f, 0.585f, 0.060f},  // SKILL (v10 hero skill)
    };

    public final float[] x = new float[COUNT], y = new float[COUNT], r = new float[COUNT];
    public float opacity = 0.9f;

    public HudLayout() { reset(); }

    public void reset() {
        for (int i = 0; i < COUNT; i++) { x[i] = DEF[i][0]; y[i] = DEF[i][1]; r[i] = DEF[i][2]; }
        opacity = 0.9f;
    }

    public void load(SharedPreferences sp) {
        reset();
        for (int i = 0; i < COUNT; i++) {
            x[i] = sp.getFloat("hud_x" + i, x[i]);
            y[i] = sp.getFloat("hud_y" + i, y[i]);
            r[i] = sp.getFloat("hud_r" + i, r[i]);
        }
        opacity = sp.getFloat("hud_op", opacity);
    }

    public void save(SharedPreferences sp) {
        SharedPreferences.Editor e = sp.edit();
        for (int i = 0; i < COUNT; i++) {
            e.putFloat("hud_x" + i, x[i]);
            e.putFloat("hud_y" + i, y[i]);
            e.putFloat("hud_r" + i, r[i]);
        }
        e.putFloat("hud_op", opacity);
        e.apply();
    }
}
