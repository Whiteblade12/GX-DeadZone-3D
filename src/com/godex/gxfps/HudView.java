package com.godex.gxfps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Modern Tactical FPS Lobby & Combat HUD overlay (native full-screen resolution).
 * Handles all touch input in view coordinates with deterministic layout rects:
 * - Live 3D Lobby: 3 Location Cards, 3 Weapon Preview Tabs, 360\u00B0 Operator Spin,
 *   HOW TO PLAY tactical briefing modal, and DEPLOY (PLAY) CTA button.
 * - Combat HUD: Vital bar with damage trail, directional hit indicator, headshot
 *   crosshair, kill-feed, rotating radar, weapon bar, and aim-while-firing touch!
 */
public class HudView extends View {

    private final GameState gs;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final RectF barRect = new RectF();

    // Deterministic UI hit rects (computed in view pixel space)
    private final RectF btnPlay = new RectF();
    private final RectF btnHelp = new RectF();
    private final RectF btnBack = new RectF();
    private final RectF helpPanel = new RectF();
    private final RectF[] mapCards = {new RectF(), new RectF(), new RectF()};
    private final RectF[] wepTabs = {new RectF(), new RectF(), new RectF()};
    private final RectF[] hudWepSlots = {new RectF(), new RectF(), new RectF()};
    private final RectF btnHudLobby = new RectF();
    private final RectF btnOverRetry = new RectF();
    private final RectF btnOverLobby = new RectF();

    private int pressedId = 0; // visual press state for lobby buttons
    private int moveId = -1, lookId = -1, fireId = -1, spinId = -1;
    private float joyX0, joyY0, joyX, joyY;
    private float lastLookX, lastLookY;
    private float lastFireX, lastFireY;
    private float lastSpinX;

    private static final float[][] WEP_STATS = {
        {0.48f, 0.68f, 0.62f}, // M9 Tactical: Dmg, FireRate, Range
        {0.96f, 0.34f, 0.38f}, // M870 Breacher
        {0.68f, 0.94f, 0.86f}  // MK18 Carbine
    };

    public HudView(Context context, GameState gs) {
        super(context);
        this.gs = gs;
        setBackgroundColor(0x00000000);
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    private void computeLayout(int W, int H) {
        float u = H / 540f;
        float pad = 20f * u;

        // Lobby left: 3 Location selector cards
        float cardW = Math.min(255f * u, W * 0.28f);
        float cardH = 66f * u;
        float startY = 178f * u;
        for (int i = 0; i < 3; i++) {
            float top = startY + i * (cardH + 10f * u);
            mapCards[i].set(pad, top, pad + cardW, top + cardH);
        }

        // Lobby right: Weapon loadout preview tabs + HOW TO PLAY + DEPLOY (PLAY)
        float rW = Math.min(295f * u, W * 0.32f);
        float rx1 = W - pad;
        float rx0 = rx1 - rW;
        float tabGap = 6f * u;
        float tabW = (rW - tabGap * 2f) / 3f;
        float tabY = 122f * u;
        for (int i = 0; i < 3; i++) {
            float tx = rx0 + i * (tabW + tabGap);
            wepTabs[i].set(tx, tabY, tx + tabW, tabY + 42f * u);
        }

        btnHelp.set(rx0, H - 156f * u, rx1, H - 104f * u);
        btnPlay.set(rx0, H - 92f * u, rx1, H - 22f * u);

        // Help modal & Back button
        float mw = Math.min(720f * u, W * 0.84f);
        float mh = 400f * u;
        helpPanel.set(W * 0.5f - mw * 0.5f, H * 0.5f - mh * 0.5f,
                      W * 0.5f + mw * 0.5f, H * 0.5f + mh * 0.5f);
        btnBack.set(W * 0.5f - 135f * u, helpPanel.bottom - 68f * u,
                    W * 0.5f + 135f * u, helpPanel.bottom - 16f * u);

        // In-game HUD: Lobby/Menu button & 3 quick-weapon slots
        float radarSize = Level.N * 4.8f * u;
        btnHudLobby.set(W - pad - radarSize - 92f * u, pad, W - pad - radarSize - 12f * u, pad + 38f * u);

        float slotW = 86f * u, slotH = 38f * u, slotGap = 8f * u;
        float totalSW = slotW * 3f + slotGap * 2f;
        float sx0 = W * 0.5f - totalSW * 0.5f;
        for (int i = 0; i < 3; i++) {
            float x = sx0 + i * (slotW + slotGap);
            hudWepSlots[i].set(x, H - 52f * u, x + slotW, H - 52f * u + slotH);
        }

        // Game Over buttons
        btnOverRetry.set(W * 0.5f - 230f * u, H * 0.66f, W * 0.5f - 10f * u, H * 0.66f + 64f * u);
        btnOverLobby.set(W * 0.5f + 10f * u, H * 0.66f, W * 0.5f + 230f * u, H * 0.66f + 64f * u);
    }

    private static boolean hit(RectF r, float x, float y, float extra) {
        return x >= r.left - extra && x <= r.right + extra && y >= r.top - extra && y <= r.bottom + extra;
    }

    private static float dist(float x0, float y0, float x1, float y1) {
        float dx = x1 - x0, dy = y1 - y0;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    // ================================================================ TOUCH INPUT
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return true;
        computeLayout(W, H);
        float u = H / 540f;
        float padTouch = 8f * u;

        int action = e.getActionMasked();
        int curState = gs.state;

        // ---- LOBBY TOUCH
        if (curState == GameState.MENU) {
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    int idx = e.getActionIndex();
                    float x = e.getX(idx), y = e.getY(idx);
                    if (gs.showHelp) {
                        if (hit(btnBack, x, y, padTouch * 1.5f) || !hit(helpPanel, x, y, 0f)) {
                            gs.showHelp = false;
                            gs.sound.play(SoundEngine.CLICK);
                        }
                        invalidate();
                        return true;
                    }
                    if (hit(btnPlay, x, y, padTouch)) {
                        pressedId = 1;
                        gs.sound.play(SoundEngine.CLICK);
                        gs.tap = true;
                        invalidate();
                        return true;
                    }
                    if (hit(btnHelp, x, y, padTouch)) {
                        pressedId = 2;
                        gs.showHelp = true;
                        gs.sound.play(SoundEngine.CLICK);
                        invalidate();
                        return true;
                    }
                    for (int i = 0; i < 3; i++) {
                        if (hit(mapCards[i], x, y, 4f * u)) {
                            gs.selectMap(i);
                            gs.sound.play(SoundEngine.CLICK);
                            invalidate();
                            return true;
                        }
                        if (hit(wepTabs[i], x, y, 4f * u)) {
                            synchronized (gs) {
                                gs.lobbyWeapon = i;
                            }
                            gs.sound.play(SoundEngine.CLICK);
                            invalidate();
                            return true;
                        }
                    }
                    // Drag center area to spin 3D Operator 360 degrees!
                    spinId = e.getPointerId(idx);
                    lastSpinX = x;
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (spinId != -1) {
                        for (int i = 0; i < e.getPointerCount(); i++) {
                            if (e.getPointerId(i) == spinId) {
                                float x = e.getX(i);
                                synchronized (gs) {
                                    gs.lobbyYaw += (x - lastSpinX) * 0.45f;
                                }
                                lastSpinX = x;
                            }
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    pressedId = 0;
                    spinId = -1;
                    break;
            }
            return true;
        }

        // ---- GAME OVER TOUCH
        if (curState == GameState.OVER) {
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                int idx = e.getActionIndex();
                float x = e.getX(idx), y = e.getY(idx);
                if (gs.time - gs.overTime > 0.85f) {
                    if (hit(btnOverLobby, x, y, padTouch)) {
                        gs.sound.play(SoundEngine.CLICK);
                        gs.returnToLobby();
                    } else {
                        gs.sound.play(SoundEngine.CLICK);
                        gs.tap = true;
                    }
                }
            }
            return true;
        }

        // ---- PLAYING TOUCH (Twin-stick + Aim-while-firing + Direct weapon slots + Lobby exit)
        float vw = W, vh = H;
        float fireX = vw - vh * 0.21f, fireY = vh * 0.70f, fireR = vh * 0.145f;
        float swX = vw - vh * 0.20f, swY = vh * 0.38f, swR = vh * 0.082f;
        float joyR = vh * 0.165f;

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                int id = e.getPointerId(idx);
                float x = e.getX(idx), y = e.getY(idx);

                if (hit(btnHudLobby, x, y, padTouch)) {
                    gs.sound.play(SoundEngine.CLICK);
                    gs.returnToLobby();
                    return true;
                }
                for (int w = 0; w < 3; w++) {
                    if (hit(hudWepSlots[w], x, y, 4f * u)) {
                        gs.selectWeaponReq = w;
                        return true;
                    }
                }
                if (dist(x, y, fireX, fireY) < fireR * 1.25f) {
                    fireId = id;
                    lastFireX = x;
                    lastFireY = y;
                    gs.fire = true;
                } else if (dist(x, y, swX, swY) < swR * 1.35f) {
                    gs.switchTap = true;
                } else if (x < vw * 0.44f && moveId == -1) {
                    moveId = id;
                    joyX0 = x; joyY0 = y;
                    joyX = x; joyY = y;
                    gs.moveF = 0f; gs.moveS = 0f;
                } else if (lookId == -1) {
                    lookId = id;
                    lastLookX = x;
                    lastLookY = y;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int id = e.getPointerId(i);
                    float x = e.getX(i), y = e.getY(i);
                    if (id == moveId) {
                        joyX = x; joyY = y;
                        float dx = x - joyX0, dy = y - joyY0;
                        float len = (float) Math.sqrt(dx * dx + dy * dy);
                        if (len < joyR * 0.10f) {
                            gs.moveF = 0f; gs.moveS = 0f;
                        } else {
                            float mag = Math.min(1f, len / joyR);
                            gs.moveS = dx / len * mag;
                            gs.moveF = -dy / len * mag;
                        }
                    } else if (id == lookId) {
                        synchronized (gs.inputLock) {
                            gs.lookYawAccum += (x - lastLookX) / vw;
                            gs.lookPitchAccum += (y - lastLookY) / vh;
                        }
                        lastLookX = x;
                        lastLookY = y;
                    } else if (id == fireId) {
                        // Aim smoothly while holding FIRE!
                        synchronized (gs.inputLock) {
                            gs.lookYawAccum += (x - lastFireX) / vw * 0.85f;
                            gs.lookPitchAccum += (y - lastFireY) / vh * 0.85f;
                        }
                        lastFireX = x;
                        lastFireY = y;
                    }
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int id = e.getPointerId(e.getActionIndex());
                if (id == moveId) {
                    moveId = -1;
                    gs.moveF = 0f; gs.moveS = 0f;
                }
                if (id == lookId) lookId = -1;
                if (id == fireId) {
                    fireId = -1;
                    gs.fire = false;
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                moveId = -1; lookId = -1; fireId = -1;
                gs.moveF = 0f; gs.moveS = 0f; gs.fire = false;
                break;
        }
        return true;
    }

    // ================================================================ DRAW OVERLAY
    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return;
        computeLayout(W, H);

        synchronized (gs) {
            if (gs.state == GameState.MENU) {
                drawLobby(c, W, H);
            } else if (gs.state == GameState.PLAYING) {
                drawHud(c, W, H);
                drawTouchUi(c, W, H);
            } else {
                drawHud(c, W, H);
                drawOver(c, W, H);
            }
        }
        postInvalidateOnAnimation();
    }

    private void drawCutCard(Canvas c, RectF r, float cut, int fillCol, int borderCol, float strokeW) {
        path.reset();
        path.moveTo(r.left + cut, r.top);
        path.lineTo(r.right, r.top);
        path.lineTo(r.right, r.bottom - cut);
        path.lineTo(r.right - cut, r.bottom);
        path.lineTo(r.left, r.bottom);
        path.lineTo(r.left, r.top + cut);
        path.close();

        p.setStyle(Paint.Style.FILL);
        p.setColor(fillCol);
        c.drawPath(path, p);

        if (strokeW > 0f) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(strokeW);
            p.setColor(borderCol);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        tp.setShader(null);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(align);
        tp.setShadowLayer(size * 0.10f, 0f, size * 0.06f, 0xDD000000);
        c.drawText(s, x, y, tp);
        tp.clearShadowLayer();
    }

    // ---------------------------------------------------------------- MODERN 3D LOBBY UI
    private void drawLobby(Canvas c, int W, int H) {
        float u = H / 540f;
        float pad = 20f * u;

        // Cinematic side/bottom soft gradients (keeps center 3D Operator crystal clear!)
        p.setShader(new LinearGradient(0, 0, W * 0.42f, 0, 0xCC060A12, 0x00060A12, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W * 0.44f, H, p);
        p.setShader(new LinearGradient(W, 0, W * 0.58f, 0, 0xCC060A12, 0x00060A12, Shader.TileMode.CLAMP));
        c.drawRect(W * 0.56f, 0, W, H, p);
        p.setShader(new LinearGradient(0, H, 0, H * 0.76f, 0xAA04070D, 0x0004070D, Shader.TileMode.CLAMP));
        c.drawRect(0, H * 0.75f, W, H, p);
        p.setShader(null);

        // ---- TOP-LEFT TITLE & CAREER BADGE
        p.setColor(0xFF00E5FF);
        c.drawRect(pad, pad + 4f * u, pad + 5f * u, pad + 56f * u, p);
        text(c, "GX DEAD ZONE", pad + 15f * u, pad + 36f * u, 36f * u, 0xFFFFFFFF, Paint.Align.LEFT);
        text(c, "TACTICAL OPS  \u2022  TRUE 3D ENGINE", pad + 16f * u, pad + 56f * u, 13.5f * u, 0xFF40C4FF, Paint.Align.LEFT);

        rect.set(pad, pad + 70f * u, mapCards[0].right, pad + 116f * u);
        drawCutCard(c, rect, 9f * u, 0xAA0D1522, 0x5540C4FF, 1.5f * u);
        text(c, "BEST SCORE", rect.left + 12f * u, rect.top + 18f * u, 11f * u, 0xFF90A4AE, Paint.Align.LEFT);
        text(c, String.valueOf(gs.best), rect.left + 12f * u, rect.top + 38f * u, 20f * u, 0xFFFFD54F, Paint.Align.LEFT);
        text(c, "MAX WAVE", rect.centerX() + 10f * u, rect.top + 18f * u, 11f * u, 0xFF90A4AE, Paint.Align.LEFT);
        text(c, "W-" + gs.bestWave, rect.centerX() + 10f * u, rect.top + 38f * u, 20f * u, 0xFF69F0AE, Paint.Align.LEFT);

        // ---- LEFT PANEL: 3 TACTICAL LOCATION CARDS
        text(c, "DEPLOYMENT ZONE", pad, 168f * u, 13f * u, 0xFFB0BEC5, Paint.Align.LEFT);
        String[] zoneDesc = {"Dusk Courtyard & Bunkers", "Clean Tech Labs & Airlocks", "Smelter Core & Warehouses"};
        int[] zoneAccent = {0xFF40C4FF, 0xFF00E5FF, 0xFFFF9100};
        for (int i = 0; i < 3; i++) {
            boolean sel = (gs.mapIndex == i);
            RectF mc = mapCards[i];
            drawCutCard(c, mc, 10f * u,
                    sel ? 0xD813263A : 0x990B121C,
                    sel ? zoneAccent[i] : 0x4478909C,
                    sel ? 2.4f * u : 1.2f * u);
            if (sel) {
                p.setColor(zoneAccent[i]);
                c.drawRect(mc.left, mc.top + 10f * u, mc.left + 4.5f * u, mc.bottom, p);
            }
            text(c, "0" + (i + 1) + "  " + Level.NAMES[i], mc.left + 13f * u, mc.top + 28f * u,
                    16.5f * u, sel ? 0xFFFFFFFF : 0xFFCFD8DC, Paint.Align.LEFT);
            text(c, zoneDesc[i], mc.left + 13f * u, mc.top + 49f * u,
                    12.5f * u, sel ? zoneAccent[i] : 0xFF78909C, Paint.Align.LEFT);
        }

        // ---- CENTER TURNTABLE HINT
        text(c, "\u25C4  DRAG OPERATOR TO INSPECT 360\u00B0  \u25BA", W * 0.50f, H - 22f * u,
                13.5f * u, 0xAA90A4AE, Paint.Align.CENTER);

        // ---- RIGHT PANEL: 3D ARMORY INSPECTOR + HOW TO PLAY + DEPLOY
        float rx0 = btnPlay.left, rx1 = btnPlay.right;
        text(c, "3D ARMORY PREVIEW", rx0, 112f * u, 13f * u, 0xFFB0BEC5, Paint.Align.LEFT);
        for (int i = 0; i < 3; i++) {
            boolean sel = (gs.lobbyWeapon == i);
            RectF wt = wepTabs[i];
            drawCutCard(c, wt, 7f * u,
                    sel ? 0xDD1A2F45 : 0x990B121C,
                    sel ? 0xFFFFD54F : 0x4478909C,
                    sel ? 2.0f * u : 1.1f * u);
            text(c, GameState.WSHORT[i], wt.centerX(), wt.centerY() + 5f * u,
                    12.5f * u, sel ? 0xFFFFD54F : 0xFFB0BEC5, Paint.Align.CENTER);
        }

        // Weapon Stat Card
        rect.set(rx0, 174f * u, rx1, 314f * u);
        drawCutCard(c, rect, 11f * u, 0xB80C1522, 0x4440C4FF, 1.4f * u);
        text(c, GameState.WNAME[gs.lobbyWeapon], rect.left + 14f * u, rect.top + 28f * u,
                18f * u, 0xFFFFFFFF, Paint.Align.LEFT);
        String role = gs.lobbyWeapon == 0 ? "Sidearm  \u2022  Infinite Reserve"
                : (gs.lobbyWeapon == 1 ? "Close Quarters  \u2022  8-Pellet Buckshot" : "Full-Auto  \u2022  Holo Red-Dot Sight");
        text(c, role, rect.left + 14f * u, rect.top + 47f * u, 12f * u, 0xFF40C4FF, Paint.Align.LEFT);

        String[] sLabels = {"DAMAGE", "FIRE RATE", "RANGE"};
        float[] st = WEP_STATS[gs.lobbyWeapon];
        for (int k = 0; k < 3; k++) {
            float sy = rect.top + 72f * u + k * 23f * u;
            text(c, sLabels[k], rect.left + 14f * u, sy, 11.5f * u, 0xFF90A4AE, Paint.Align.LEFT);
            float bx0 = rect.left + 92f * u, bx1 = rect.right - 14f * u;
            p.setColor(0x66000000);
            barRect.set(bx0, sy - 9f * u, bx1, sy - 1f * u);
            c.drawRoundRect(barRect, 4f * u, 4f * u, p);
            p.setColor(k == 0 ? 0xFFFF5252 : (k == 1 ? 0xFFFFD54F : 0xFF40C4FF));
            barRect.set(bx0, sy - 9f * u, bx0 + (bx1 - bx0) * st[k], sy - 1f * u);
            c.drawRoundRect(barRect, 4f * u, 4f * u, p);
        }

        // HOW TO PLAY Button
        drawCutCard(c, btnHelp, 10f * u,
                pressedId == 2 ? 0xEE1E3A56 : 0xCC101E2E,
                0xFF40C4FF, 1.8f * u);
        text(c, "HOW TO PLAY", btnHelp.centerX(), btnHelp.centerY() + 7f * u,
                18f * u, 0xFFECEFF1, Paint.Align.CENTER);

        // DEPLOY / PLAY Primary CTA Button
        float pulse = 0.92f + 0.08f * (float) Math.sin(gs.time * 4.0f);
        path.reset();
        float cut = 13f * u;
        path.moveTo(btnPlay.left + cut, btnPlay.top);
        path.lineTo(btnPlay.right, btnPlay.top);
        path.lineTo(btnPlay.right, btnPlay.bottom - cut);
        path.lineTo(btnPlay.right - cut, btnPlay.bottom);
        path.lineTo(btnPlay.left, btnPlay.bottom);
        path.lineTo(btnPlay.left, btnPlay.top + cut);
        path.close();
        p.setShader(new LinearGradient(btnPlay.left, btnPlay.top, btnPlay.right, btnPlay.bottom,
                pressedId == 1 ? 0xFFFF6D00 : 0xFFFF3D00,
                pressedId == 1 ? 0xFFD50000 : 0xFFB71C1C, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.4f * u);
        p.setColor(((int) (220 * pulse) << 24) | 0x00FFD54F);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "DEPLOY  \u25B6", btnPlay.centerX(), btnPlay.centerY() + 4f * u,
                26f * u, 0xFFFFFFFF, Paint.Align.CENTER);
        text(c, Level.NAMES[gs.mapIndex], btnPlay.centerX(), btnPlay.bottom - 9f * u,
                11.5f * u, 0xFFFFE082, Paint.Align.CENTER);

        // ---- HOW TO PLAY MODAL
        if (gs.showHelp) {
            p.setColor(0xCC03060B);
            c.drawRect(0, 0, W, H, p);
            drawCutCard(c, helpPanel, 16f * u, 0xF20D1724, 0xFF40C4FF, 2.4f * u);
            text(c, "TACTICAL BRIEFING  \u2022  CONTROLS", helpPanel.centerX(), helpPanel.top + 44f * u,
                    26f * u, 0xFF40C4FF, Paint.Align.CENTER);

            float lx = helpPanel.left + 36f * u;
            float ty = helpPanel.top + 92f * u;
            float gap = 46f * u;
            text(c, "01  MOVEMENT:", lx, ty, 17f * u, 0xFFFFD54F, Paint.Align.LEFT);
            text(c, "Left-side floating joystick to sprint & strafe around 3D cover.", lx + 165f * u, ty, 16.5f * u, 0xFFECEFF1, Paint.Align.LEFT);

            text(c, "02  3D AIMING:", lx, ty + gap, 17f * u, 0xFFFFD54F, Paint.Align.LEFT);
            text(c, "Drag right side to aim 360\u00B0 + up/down. Aim for HEADSHOTS (1.75x DMG)!", lx + 165f * u, ty + gap, 16.5f * u, 0xFFECEFF1, Paint.Align.LEFT);

            text(c, "03  WEAPONS:", lx, ty + gap * 2f, 17f * u, 0xFFFFD54F, Paint.Align.LEFT);
            text(c, "Hold FIRE (you can slide thumb while firing!). Tap weapon bar or SWAP.", lx + 165f * u, ty + gap * 2f, 16.5f * u, 0xFFECEFF1, Paint.Align.LEFT);

            text(c, "04  HOSTILES:", lx, ty + gap * 3f, 17f * u, 0xFFFFD54F, Paint.Align.LEFT);
            text(c, "Raiders (Machete), Spec-Ops Soldiers (Carbines), Juggernauts (Minigun).", lx + 165f * u, ty + gap * 3f, 16.5f * u, 0xFFECEFF1, Paint.Align.LEFT);

            text(c, "05  SURVIVAL:", lx, ty + gap * 4f, 17f * u, 0xFFFFD54F, Paint.Align.LEFT);
            text(c, "Collect glowing 3D Shotguns, Carbines, Medkits & Ammo across waves.", lx + 165f * u, ty + gap * 4f, 16.5f * u, 0xFFECEFF1, Paint.Align.LEFT);

            drawCutCard(c, btnBack, 10f * u, 0xFFD50000, 0xFFFFD54F, 2f * u);
            text(c, "BACK TO LOBBY", btnBack.centerX(), btnBack.centerY() + 8f * u,
                    20f * u, 0xFFFFFFFF, Paint.Align.CENTER);
        }
    }

    // ---------------------------------------------------------------- COMBAT HUD
    private void drawHud(Canvas c, int W, int H) {
        float u = H / 540f;
        float pad = 18f * u;

        // Top-left Vital / Health Card with smooth delayed damage trail
        rect.set(pad, pad, pad + 248f * u, pad + 56f * u);
        drawCutCard(c, rect, 10f * u, 0x9909101A, 0x5540C4FF, 1.5f * u);
        text(c, "VITALS", pad + 12f * u, pad + 20f * u, 12f * u, 0xFF40C4FF, Paint.Align.LEFT);
        text(c, String.valueOf((int) Math.ceil(gs.hp)), pad + 12f * u, pad + 47f * u, 28f * u,
                gs.hp > 30f ? 0xFFFFFFFF : 0xFFFF5252, Paint.Align.LEFT);

        float bx = pad + 82f * u, bw = 152f * u, by0 = pad + 28f * u, by1 = pad + 44f * u;
        p.setColor(0x88000000);
        barRect.set(bx, by0, bx + bw, by1);
        c.drawRoundRect(barRect, 5f * u, 5f * u, p);
        // White/red delayed damage trail
        if (gs.hpTrail > gs.hp) {
            p.setColor(0xCCFF5252);
            barRect.set(bx, by0, bx + bw * (gs.hpTrail / 100f), by1);
            c.drawRoundRect(barRect, 5f * u, 5f * u, p);
        }
        p.setShader(new LinearGradient(bx, 0, bx + bw, 0,
                gs.hp > 30f ? 0xFF00E676 : 0xFFFF1744,
                gs.hp > 30f ? 0xFF40C4FF : 0xFFFF8A80, Shader.TileMode.CLAMP));
        barRect.set(bx, by0, bx + bw * (gs.hp / 100f), by1);
        c.drawRoundRect(barRect, 5f * u, 5f * u, p);
        p.setShader(null);

        // Top-center Wave, Hostiles & Score
        rect.set(W * 0.5f - 145f * u, pad, W * 0.5f + 145f * u, pad + 52f * u);
        drawCutCard(c, rect, 9f * u, 0x8809101A, 0x44FFFFFF, 1.2f * u);
        text(c, "WAVE " + gs.wave + "  \u2022  " + Level.NAMES[gs.mapIndex],
                W * 0.5f, pad + 21f * u, 14.5f * u, 0xFFFFD54F, Paint.Align.CENTER);
        int alive = gs.toSpawn;
        for (int i = 0; i < gs.enemies.size(); i++) {
            if (!gs.enemies.get(i).dead) alive++;
        }
        text(c, "HOSTILES " + alive + "    SCORE " + gs.score,
                W * 0.5f, pad + 42f * u, 16f * u, 0xFFECEFF1, Paint.Align.CENTER);

        // Top-right LOBBY button + Radar Minimap
        drawCutCard(c, btnHudLobby, 7f * u, 0x990D1724, 0x6690A4AE, 1.3f * u);
        text(c, "LOBBY", btnHudLobby.centerX(), btnHudLobby.centerY() + 5f * u,
                13f * u, 0xFFCFD8DC, Paint.Align.CENTER);
        drawMinimap(c, W, H, u);

        // Bottom Weapon Quick-Slots + Ammo Counter
        for (int i = 0; i < 3; i++) {
            RectF sl = hudWepSlots[i];
            boolean cur = (gs.weapon == i);
            boolean owned = gs.own[i];
            drawCutCard(c, sl, 6f * u,
                    cur ? 0xCC18324C : (owned ? 0x8809101A : 0x4405080D),
                    cur ? 0xFFFFD54F : (owned ? 0x5578909C : 0x2278909C),
                    cur ? 2.0f * u : 1.0f * u);
            String label = (i + 1) + " " + GameState.WSHORT[i];
            text(c, label, sl.centerX(), sl.top + 16f * u, 11f * u,
                    cur ? 0xFFFFD54F : (owned ? 0xFFCFD8DC : 0x5590A4AE), Paint.Align.CENTER);
            String am = !owned ? "LOCKED" : (gs.ammo[i] < 0 ? "INF" : String.valueOf(gs.ammo[i]));
            text(c, am, sl.centerX(), sl.bottom - 6f * u, 13f * u,
                    !owned ? 0x4490A4AE : (gs.ammo[i] == 0 ? 0xFFFF5252 : 0xFFFFFFFF), Paint.Align.CENTER);
        }

        drawCrosshair(c, W, H, u);

        // Kill-feed notification under top bar
        if (gs.killFeedT > 0f) {
            float a = Math.min(1f, gs.killFeedT * 1.5f);
            int col = gs.killFeedText.startsWith("HEADSHOT") ? 0x00FFD54F : 0x0069F0AE;
            text(c, gs.killFeedText, W * 0.5f, pad + 82f * u, 20f * u,
                    ((int) (255 * a) << 24) | col, Paint.Align.CENTER);
        }

        // Wave / Pickup banner
        if (gs.popT > 0f) {
            float a = Math.min(1f, gs.popT);
            text(c, gs.popText, W * 0.5f, H * 0.29f, 40f * u,
                    ((int) (255 * a) << 24) | 0x00FFFFFF, Paint.Align.CENTER);
        }

        // Red vignette + directional damage arc!
        if (gs.hitFlash > 0f) {
            p.setShader(new RadialGradient(W * 0.5f, H * 0.5f, Math.max(W, H) * 0.7f,
                    new int[]{0x00FF0000, 0x00FF0000, ((int) (165 * gs.hitFlash) << 24) | 0x00D50000},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
            p.setShader(null);

            // Directional damage indicator arc around crosshair
            float arcR = 92f * u;
            rect.set(W * 0.5f - arcR, H * 0.5f - arcR, W * 0.5f + arcR, H * 0.5f + arcR);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(7f * u);
            p.setColor(((int) (220 * gs.hitFlash) << 24) | 0x00FF1744);
            // hurtAngle = 0 means in front (-90 deg on Android Canvas), +PI/2 means right (0 deg on Canvas)
            float deg = (float) Math.toDegrees(gs.hurtAngle) - 90f;
            c.drawArc(rect, deg - 26f, 52f, false, p);
            p.setStyle(Paint.Style.FILL);
        }

        if (gs.state == GameState.PLAYING && gs.hp < 30f) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(gs.time * 6f);
            p.setShader(new RadialGradient(W * 0.5f, H * 0.5f, Math.max(W, H) * 0.7f,
                    new int[]{0x00FF0000, 0x00FF0000, ((int) (85 * pulse) << 24) | 0x00B71C1C},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
            p.setShader(null);
        }
    }

    private void drawCrosshair(Canvas c, int W, int H, float u) {
        float cx = W * 0.5f, cy = H * 0.5f;
        float gap = (6f + gs.recoil * 11f + gs.moveAmt * 4f + (gs.weapon == 1 ? 9f : 0f)) * u;
        float len = 9f * u;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.1f * u);
        p.setColor(0xAA000000);
        c.drawLine(cx - gap - len, cy + 1f, cx - gap, cy + 1f, p);
        c.drawLine(cx + gap, cy + 1f, cx + gap + len, cy + 1f, p);

        p.setColor(gs.hitMarker > 0f ? (gs.critMarker ? 0xFFFFD54F : 0xFFFF3B30) : 0xDDFFFFFF);
        c.drawLine(cx - gap - len, cy, cx - gap, cy, p);
        c.drawLine(cx + gap, cy, cx + gap + len, cy, p);
        c.drawLine(cx, cy - gap - len, cx, cy - gap, p);
        c.drawLine(cx, cy + gap, cx, cy + gap + len, p);

        if (gs.hitMarker > 0f) {
            float h2 = (gs.critMarker ? 15f : 11f) * u;
            p.setStrokeWidth((gs.critMarker ? 3.0f : 2.2f) * u);
            c.drawLine(cx - h2, cy - h2, cx - h2 * 0.42f, cy - h2 * 0.42f, p);
            c.drawLine(cx + h2, cy - h2, cx + h2 * 0.42f, cy - h2 * 0.42f, p);
            c.drawLine(cx - h2, cy + h2, cx - h2 * 0.42f, cy + h2 * 0.42f, p);
            c.drawLine(cx + h2, cy + h2, cx + h2 * 0.42f, cy + h2 * 0.42f, p);
        }
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy, 1.8f * u, p);
    }

    private void drawMinimap(Canvas c, int W, int H, float u) {
        float cs = 4.8f * u;
        float ox = W - 18f * u - Level.N * cs;
        float oy = 18f * u;
        rect.set(ox - 4f * u, oy - 4f * u, ox + Level.N * cs + 4f * u, oy + Level.N * cs + 4f * u);
        drawCutCard(c, rect, 6f * u, 0x99060B12, 0x6640C4FF, 1.4f * u);

        p.setColor(0x6690A4AE);
        for (int y = 0; y < Level.N; y++) {
            for (int x = 0; x < Level.N; x++) {
                if (gs.map[y][x] > 0) {
                    c.drawRect(ox + x * cs, oy + y * cs, ox + (x + 1) * cs, oy + (y + 1) * cs, p);
                }
            }
        }
        // FOV cone on radar
        float px = ox + gs.posX * cs, py = oy + gs.posY * cs;
        path.reset();
        path.moveTo(px, py);
        float aL = gs.ang - 0.58f, aR = gs.ang + 0.58f;
        path.lineTo(px + (float) Math.cos(aL) * cs * 5.2f, py + (float) Math.sin(aL) * cs * 5.2f);
        path.lineTo(px + (float) Math.cos(aR) * cs * 5.2f, py + (float) Math.sin(aR) * cs * 5.2f);
        path.close();
        p.setColor(0x2840C4FF);
        c.drawPath(path, p);

        p.setColor(0xFF40C4FF);
        for (int i = 0; i < gs.picks.size(); i++) {
            GameState.Pick pk = gs.picks.get(i);
            if (pk.active) c.drawCircle(ox + pk.x * cs, oy + pk.y * cs, cs * 0.36f, p);
        }
        p.setColor(0xFFFF5252);
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.dead) c.drawCircle(ox + e.x * cs, oy + e.y * cs, cs * 0.52f, p);
        }
        p.setColor(0xFF00E676);
        c.drawCircle(px, py, cs * 0.65f, p);
    }

    private void drawTouchUi(Canvas c, int W, int H) {
        float vw = W, vh = H;
        float fireX = vw - vh * 0.21f, fireY = vh * 0.70f, fireR = vh * 0.145f;
        float swX = vw - vh * 0.20f, swY = vh * 0.38f, swR = vh * 0.082f;
        float joyR = vh * 0.165f;

        // Tactical FIRE button
        p.setColor(gs.fire ? 0x77FF3D00 : 0x28FFFFFF);
        c.drawCircle(fireX, fireY, fireR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setColor(gs.fire ? 0xFFFFD54F : 0x88FFFFFF);
        c.drawCircle(fireX, fireY, fireR, p);
        c.drawCircle(fireX, fireY, fireR * 0.42f, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "FIRE", fireX, fireY + fireR * 0.66f, fireR * 0.25f, 0xCCFFFFFF, Paint.Align.CENTER);

        // SWAP button
        p.setColor(0x28FFFFFF);
        c.drawCircle(swX, swY, swR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0x8840C4FF);
        c.drawCircle(swX, swY, swR, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "SWAP", swX, swY + swR * 0.16f, swR * 0.38f, 0xDDFFFFFF, Paint.Align.CENTER);

        // Left Virtual Thumbstick
        float bx, by, kx, ky;
        if (moveId != -1) {
            bx = joyX0; by = joyY0;
            float dx = joyX - joyX0, dy = joyY - joyY0;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len > joyR) {
                dx = dx / len * joyR;
                dy = dy / len * joyR;
            }
            kx = bx + dx; ky = by + dy;
        } else {
            bx = vw * 0.15f; by = vh * 0.72f;
            kx = bx; ky = by;
        }
        p.setColor(moveId != -1 ? 0x2440C4FF : 0x14FFFFFF);
        c.drawCircle(bx, by, joyR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.6f);
        p.setColor(moveId != -1 ? 0x9940C4FF : 0x55FFFFFF);
        c.drawCircle(bx, by, joyR, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(moveId != -1 ? 0xCC40C4FF : 0x55FFFFFF);
        c.drawCircle(kx, ky, joyR * 0.36f, p);
    }

    private void drawOver(Canvas c, int W, int H) {
        float u = H / 540f;
        float t = gs.time - gs.overTime;
        float f = Math.min(1f, t / 0.7f);
        p.setColor(((int) (205 * f) << 24) | 0x00120406);
        c.drawRect(0, 0, W, H, p);
        if (f < 0.4f) return;

        text(c, "MISSION FAILED", W * 0.5f, H * 0.27f, 64f * u, 0xFFFF3D00, Paint.Align.CENTER);
        text(c, "WAVE " + gs.wave + "   \u2022   ELIMINATIONS " + gs.kills
                + "   \u2022   HEADSHOTS " + gs.headshots + "   \u2022   SCORE " + gs.score,
                W * 0.5f, H * 0.41f, 22f * u, 0xFFECEFF1, Paint.Align.CENTER);

        text(c, gs.newBest ? "\u2605  NEW RECORD SCORE!  \u2605" : ("PERSONAL BEST: " + gs.best),
                W * 0.5f, H * 0.52f, 26f * u, 0xFFFFD54F, Paint.Align.CENTER);

        if (t > 0.85f) {
            drawCutCard(c, btnOverRetry, 10f * u, 0xFFE63900, 0xFFFFD54F, 2.0f * u);
            text(c, "REDEPLOY  \u25B6", btnOverRetry.centerX(), btnOverRetry.centerY() + 8f * u,
                    22f * u, 0xFFFFFFFF, Paint.Align.CENTER);

            drawCutCard(c, btnOverLobby, 10f * u, 0xDD142436, 0xFF40C4FF, 1.8f * u);
            text(c, "MAIN LOBBY", btnOverLobby.centerX(), btnOverLobby.centerY() + 8f * u,
                    22f * u, 0xFFECEFF1, Paint.Align.CENTER);
        }
    }
}
