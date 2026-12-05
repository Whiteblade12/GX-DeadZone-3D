package com.godex.gxfps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * GX Dead Zone v5.0 - Free Fire Pro Battlegrounds HUD (graphical PNG icon set, compass, damage numbers) & Interactive 3D Lobby Overlay.
 * All UI drawing and multi-touch hit-testing use view pixel coordinates (getWidth x getHeight)
 * for 100% reliable touch alignment across every Android phone & tablet screen ratio.
 */
public class HudView extends View {

    private final GameState gs;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Path path = new Path();

    // Lobby / Modal Buttons
    private final RectF[] rModeCards = {new RectF(), new RectF(), new RectF()};
    private final RectF rStartMatch = new RectF();
    private final RectF rHowTo = new RectF();
    private final RectF rSoundBtn = new RectF();
    private final RectF rBackLobby = new RectF();
    private final RectF rResume = new RectF();
    private final RectF rRestart = new RectF();
    private final RectF rQuitLobby = new RectF();

    // In-Game Pro Free Fire HUD Controls
    private final RectF rPause = new RectF();
    private final RectF rCamMode = new RectF();      // TPP / FPP toggle
    private final RectF rWeaponCard = new RectF();   // Top-right weapon box (tap to cycle)
    private final RectF rReloadBtn = new RectF();    // Reload 'R' button
    private final RectF[] rSlotPills = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};

    private final RectF rSprintBtn = new RectF();    // RUN >> Auto-Sprint
    private final RectF rLeftFire = new RectF();     // Claw / Left Fire
    private final RectF rRightFire = new RectF();    // Main Drag-Headshot Fire!
    private final RectF rScopeBtn = new RectF();     // ADS / 4x Scope
    private final RectF rJumpBtn = new RectF();      // Jump
    private final RectF rCrouchBtn = new RectF();    // Crouch
    private final RectF rGlooBtn = new RectF();      // Deploy 3D Gloo Wall Shield!
    private final RectF rMedkitBtn = new RectF();    // Quick Heal Medkit
    private final RectF rDriveBtn = new RectF();     // Contextual DRIVE / EXIT Vehicle!

    // Multi-touch pointer tracking (supports simultaneous Move + Look + Fire/Jump/Scope/Gloo!)
    private int movePtr = -1;
    private float joyCenterX, joyCenterY, joyRadius;
    private float joyKnobX, joyKnobY;

    private int lookPtr = -1;
    private float lastLookX, lastLookY;

    private int rightFirePtr = -1;
    private float lastFireX, lastFireY;
    private int leftFirePtr = -1;

    // v5.0 supersampled PNG icon set + real 3D weapon silhouettes (baked from the in-game models)
    private final Bitmap icFire, icScope, icJump, icCrouch, icSprint, icGloo, icMedkit, icDrive;
    private final Bitmap[] wpnIcons = new Bitmap[5];
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private final float[] projTmp = new float[4];

    public HudView(Context ctx, GameState gs) {
        super(ctx);
        this.gs = gs;
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        android.content.res.AssetManager am = ctx.getAssets();
        icFire = GxAssets.loadBitmap(am, "ui/ic_fire.png");
        icScope = GxAssets.loadBitmap(am, "ui/ic_scope.png");
        icJump = GxAssets.loadBitmap(am, "ui/ic_jump.png");
        icCrouch = GxAssets.loadBitmap(am, "ui/ic_crouch.png");
        icSprint = GxAssets.loadBitmap(am, "ui/ic_sprint.png");
        icGloo = GxAssets.loadBitmap(am, "ui/ic_gloo.png");
        icMedkit = GxAssets.loadBitmap(am, "ui/ic_medkit.png");
        icDrive = GxAssets.loadBitmap(am, "ui/ic_drive.png");
        for (int i = 0; i < 5; i++) wpnIcons[i] = GxAssets.loadBitmap(am, "ui/wpn_" + i + ".png");
    }

    /** Graphical round button: PNG icon (with pressed/active glow) + small caption + optional count badge. */
    private void drawIconBtn(Canvas c, RectF outRect, float cx, float cy, float rad, Bitmap icon,
                             boolean active, String caption, String badge, float u) {
        outRect.set(cx - rad, cy - rad, cx + rad, cy + rad);
        if (icon == null) {
            drawRoundBtn(c, outRect, cx, cy, rad, active ? Color.argb(225, 248, 174, 24) : Color.argb(160, 18, 28, 44),
                    Color.rgb(220, 235, 255), caption, rad * 0.32f);
            return;
        }
        if (active) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(95, 255, 205, 60));
            c.drawCircle(cx, cy, rad * 1.14f, p);
        }
        bp.setAlpha(active ? 255 : 215);
        float s = active ? 1.06f : 1f;
        dst.set(cx - rad * s, cy - rad * s, cx + rad * s, cy + rad * s);
        c.drawBitmap(icon, null, dst, bp);
        if (caption != null && caption.length() > 0) {
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(u * 0.018f);
            tp.setColor(Color.argb(150, 0, 0, 0));
            c.drawText(caption, cx + 1.5f, cy + rad + u * 0.024f + 1.5f, tp);
            tp.setColor(Color.argb(235, 235, 244, 255));
            c.drawText(caption, cx, cy + rad + u * 0.024f, tp);
        }
        if (badge != null) {
            float bx = cx + rad * 0.72f, by = cy - rad * 0.72f, br = rad * 0.34f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.rgb(255, 196, 36));
            c.drawCircle(bx, by, br, p);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(br * 1.15f);
            tp.setColor(Color.rgb(24, 18, 6));
            c.drawText(badge, bx, by + br * 0.40f, tp);
        }
    }

    /** Free Fire style top compass ribbon with N/E/S/W + degree ticks centred on the view heading. */
    private void drawCompass(Canvas c, int w, int h, float u) {
        float cw = w * 0.30f, ch = h * 0.048f;
        float cx = w * 0.5f, top = h * 0.118f;
        rf.set(cx - cw * 0.5f, top, cx + cw * 0.5f, top + ch);
        fillRound(c, rf, u * 0.012f, Color.argb(120, 8, 14, 24), Color.argb(70, 255, 255, 255), u * 0.0018f);
        // heading: yaw=0 faces +Z (south on minimap), convert to compass degrees with +Z = 180
        float heading = (float) Math.toDegrees(-gs.yaw) + 180f;
        heading = ((heading % 360f) + 360f) % 360f;
        float pxPerDeg = cw / 110f;
        c.save();
        c.clipRect(rf);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.0022f);
        tp.setTextAlign(Paint.Align.CENTER);
        for (int d = -60; d <= 60; d += 5) {
            float deg = (float) Math.floor(heading / 5f) * 5f + d;
            float x = cx + (deg - heading) * pxPerDeg;
            int nd = (int) (((deg % 360f) + 360f) % 360f);
            boolean major = nd % 45 == 0;
            p.setColor(Color.argb(major ? 230 : 120, 235, 242, 255));
            c.drawLine(x, top + ch * (major ? 0.55f : 0.70f), x, top + ch * 0.95f, p);
            if (major) {
                String lbl;
                switch (nd) {
                    case 0: lbl = "N"; break;
                    case 45: lbl = "NE"; break;
                    case 90: lbl = "E"; break;
                    case 135: lbl = "SE"; break;
                    case 180: lbl = "S"; break;
                    case 225: lbl = "SW"; break;
                    case 270: lbl = "W"; break;
                    default: lbl = "NW"; break;
                }
                tp.setTextSize(u * 0.020f);
                tp.setColor(nd == 0 ? Color.rgb(255, 92, 72) : Color.WHITE);
                c.drawText(lbl, x, top + ch * 0.48f, tp);
            } else if (nd % 15 == 0) {
                tp.setTextSize(u * 0.013f);
                tp.setColor(Color.argb(160, 220, 230, 245));
                c.drawText(String.valueOf(nd), x, top + ch * 0.45f, tp);
            }
        }
        c.restore();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(255, 204, 48));
        path.reset();
        path.moveTo(cx, top + ch + u * 0.002f);
        path.lineTo(cx - u * 0.009f, top + ch + u * 0.014f);
        path.lineTo(cx + u * 0.009f, top + ch + u * 0.014f);
        path.close();
        c.drawPath(path, p);
    }

    /** Floating world-space damage numbers projected with the renderer's last view-projection matrix. */
    private void drawDamageNumbers(Canvas c, int w, int h, float u) {
        if (!gs.viewProjValid) return;
        float[] m = gs.lastViewProj;
        tp.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < gs.dmgPopups.size(); i++) {
            float[] d = gs.dmgPopups.get(i);
            float x = d[0], y = d[1], z = d[2];
            float cxp = m[0] * x + m[4] * y + m[8] * z + m[12];
            float cyp = m[1] * x + m[5] * y + m[9] * z + m[13];
            float cwp = m[3] * x + m[7] * y + m[11] * z + m[15];
            if (cwp <= 0.05f) continue;
            float sx = (cxp / cwp * 0.5f + 0.5f) * w;
            float sy = (1f - (cyp / cwp * 0.5f + 0.5f)) * h;
            float life = Math.max(0f, Math.min(1f, d[4] / 0.9f));
            float pop = 1f + (1f - life) * 0.15f + (life > 0.85f ? (life - 0.85f) * 3f : 0f);
            boolean head = d[5] > 0.5f;
            tp.setTextSize(u * (head ? 0.050f : 0.040f) * pop);
            int a = (int) (255 * Math.min(1f, life * 2.2f));
            String txt = String.valueOf((int) d[3]);
            tp.setColor(Color.argb((int) (a * 0.6f), 0, 0, 0));
            c.drawText(txt, sx + u * 0.003f, sy + u * 0.003f, tp);
            tp.setColor(head ? Color.argb(a, 255, 62, 48) : Color.argb(a, 255, 236, 120));
            c.drawText(txt, sx, sy, tp);
        }
    }

    private void drawStreakBanner(Canvas c, int w, int h, float u) {
        if (gs.streakBannerTimer <= 0f || gs.streakText.length() == 0) return;
        float t = gs.streakBannerTimer;
        float a = Math.min(1f, t * 2f);
        float slide = t > 2.1f ? (t - 2.1f) * 3f : 0f;
        float bw = w * 0.34f, bh = h * 0.085f;
        float bx = (w - bw) * 0.5f + slide * w * 0.3f, by = h * 0.30f;
        rf.set(bx, by, bx + bw, by + bh);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(bx, by, bx + bw * 0.5f, by,
                new int[]{Color.argb(0, 200, 30, 24), Color.argb((int) (225 * a), 210, 36, 26), Color.argb(0, 200, 30, 24)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.MIRROR));
        c.drawRect(rf, p);
        p.setShader(null);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(u * 0.052f);
        tp.setColor(Color.argb((int) (255 * a), 255, 228, 92));
        c.drawText(gs.streakText, w * 0.5f + slide * w * 0.3f, by + bh * 0.70f, tp);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        synchronized (gs) {
            switch (gs.screen) {
                case GameState.SCREEN_LOBBY:
                    drawLobby(c, w, h);
                    break;
                case GameState.SCREEN_HOWTO:
                    drawHowTo(c, w, h);
                    break;
                case GameState.SCREEN_PLAYING:
                    drawPlayingHud(c, w, h);
                    break;
                case GameState.SCREEN_PAUSED:
                    drawPlayingHud(c, w, h);
                    drawPauseModal(c, w, h);
                    break;
                case GameState.SCREEN_GAMEOVER:
                    drawPlayingHud(c, w, h);
                    drawEndScreen(c, w, h, false);
                    break;
                case GameState.SCREEN_VICTORY:
                    drawPlayingHud(c, w, h);
                    drawEndScreen(c, w, h, true);
                    break;
            }
        }
    }

    // ================================================================ FREE FIRE 3D LOBBY
    private void drawLobby(Canvas c, int w, int h) {
        float u = Math.min(w, h);

        // Subtle top & right cinematic gradient vignette (keeps center-left open for 3D Hero & Jeep!)
        p.setShader(new LinearGradient(w * 0.48f, 0, w, 0,
                Color.argb(0, 8, 14, 24), Color.argb(195, 8, 14, 26), Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawRect(w * 0.48f, 0, w, h, p);
        p.setShader(null);

        // Top-Left Title Badge + Best Score + Sound Toggle
        rf.set(w * 0.028f, h * 0.035f, w * 0.46f, h * 0.195f);
        fillRound(c, rf, u * 0.025f, Color.argb(175, 10, 16, 28), Color.argb(210, 255, 196, 36), u * 0.004f);

        tp.setTextAlign(Paint.Align.LEFT);
        tp.setTextSize(u * 0.056f);
        tp.setColor(Color.rgb(255, 204, 42));
        c.drawText("GX DEAD ZONE", rf.left + u * 0.03f, rf.top + u * 0.068f, tp);
        tp.setTextSize(u * 0.026f);
        tp.setColor(Color.rgb(215, 234, 255));
        c.drawText("BATTLEGROUNDS 3D  \u2022  NEXT-GEN v5.0  \u2022  GLES 3.0", rf.left + u * 0.03f, rf.top + u * 0.112f, tp);

        // Best score & Sound button at top-right
        rSoundBtn.set(w * 0.84f, h * 0.04f, w * 0.972f, h * 0.115f);
        fillRound(c, rSoundBtn, u * 0.02f, Color.argb(185, 16, 24, 38),
                gs.sound.isEnabled() ? Color.rgb(72, 226, 150) : Color.rgb(150, 160, 175), u * 0.003f);
        drawCenteredText(c, gs.sound.isEnabled() ? "SFX: ON" : "SFX: OFF", rSoundBtn, u * 0.026f, Color.WHITE);

        // Bottom-left Character & Vehicle Showcase Tag
        rf.set(w * 0.028f, h * 0.82f, w * 0.43f, h * 0.945f);
        fillRound(c, rf, u * 0.02f, Color.argb(165, 10, 16, 28), Color.argb(140, 80, 190, 255), u * 0.003f);
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setTextSize(u * 0.027f);
        tp.setColor(Color.rgb(255, 212, 64));
        c.drawText("BEST SCORE: " + gs.highScore, rf.left + u * 0.028f, rf.top + u * 0.048f, tp);
        tp.setTextSize(u * 0.023f);
        tp.setColor(Color.rgb(190, 224, 250));
        c.drawText("TPP/FPP \u2022 Gloo Shield \u2022 4x4 Jeep & Pickup \u2022 2-Story Houses", rf.left + u * 0.028f, rf.top + u * 0.090f, tp);

        // Right-Side Mode Selection Cards (CLASSIC BR / CLASH TDM / SURVIVAL)
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setTextSize(u * 0.028f);
        tp.setColor(Color.rgb(255, 214, 78));
        c.drawText("SELECT BATTLE MODE", w * 0.54f, h * 0.175f, tp);

        float cardTop = h * 0.20f;
        float cardH = h * 0.155f;
        float gap = h * 0.022f;
        for (int i = 0; i < 3; i++) {
            float y0 = cardTop + i * (cardH + gap);
            rModeCards[i].set(w * 0.54f, y0, w * 0.972f, y0 + cardH);
            boolean sel = (gs.gameMode == i);
            int bg = sel ? Color.argb(225, 38, 30, 12) : Color.argb(175, 14, 22, 36);
            int brd = sel ? Color.rgb(255, 198, 32) : Color.argb(135, 100, 135, 175);
            fillRound(c, rModeCards[i], u * 0.022f, bg, brd, sel ? u * 0.0055f : u * 0.003f);

            tp.setTextAlign(Paint.Align.LEFT);
            tp.setTextSize(u * 0.036f);
            tp.setColor(sel ? Color.rgb(255, 208, 46) : Color.WHITE);
            c.drawText((sel ? "\u25B6  " : "") + Level.MODE_NAMES[i],
                    rModeCards[i].left + u * 0.028f, rModeCards[i].top + cardH * 0.44f, tp);

            tp.setTextSize(u * 0.021f);
            tp.setColor(sel ? Color.rgb(245, 235, 205) : Color.rgb(175, 196, 220));
            c.drawText(Level.MODE_SUBS[i],
                    rModeCards[i].left + u * 0.028f, rModeCards[i].top + cardH * 0.78f, tp);
        }

        // HOW TO PLAY + Iconic Free Fire Golden START Button!
        rHowTo.set(w * 0.54f, h * 0.76f, w * 0.715f, h * 0.935f);
        fillRound(c, rHowTo, u * 0.024f, Color.argb(195, 18, 30, 48), Color.rgb(92, 188, 255), u * 0.0035f);
        drawCenteredText(c, "CONTROLS", rHowTo, u * 0.029f, Color.rgb(205, 236, 255));

        rStartMatch.set(w * 0.732f, h * 0.76f, w * 0.972f, h * 0.935f);
        p.setShader(new LinearGradient(rStartMatch.left, rStartMatch.top, rStartMatch.left, rStartMatch.bottom,
                Color.rgb(255, 214, 48), Color.rgb(242, 142, 14), Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(rStartMatch, u * 0.026f, u * 0.026f, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.005f);
        p.setColor(Color.rgb(255, 244, 175));
        c.drawRoundRect(rStartMatch, u * 0.026f, u * 0.026f, p);
        drawCenteredText(c, "START", rStartMatch, u * 0.048f, Color.rgb(22, 16, 8));
    }

    private void drawHowTo(Canvas c, int w, int h) {
        c.drawColor(Color.argb(195, 8, 12, 22));
        float u = Math.min(w, h);
        rf.set(w * 0.09f, h * 0.08f, w * 0.91f, h * 0.92f);
        fillRound(c, rf, u * 0.03f, Color.argb(238, 14, 22, 36), Color.rgb(255, 198, 38), u * 0.0045f);

        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(u * 0.050f);
        tp.setColor(Color.rgb(255, 206, 48));
        c.drawText("PRO FREE FIRE CONTROLS & FEATURES", w * 0.5f, h * 0.18f, tp);

        String[] lines = {
            "\u2022 MOVE & SPRINT: Bottom-left Joystick + [RUN >>] Auto-Sprint lock button.",
            "\u2022 AIM & DRAG-HEADSHOT: Drag right screen OR drag upward while holding Right [FIRE]!",
            "\u2022 STANCE & VIEW: [TPP / FPP] switches 3rd-Person <-> 1st-Person! [JUMP] & [CROUCH] anytime.",
            "\u2022 SCOPE & WEAPONS: Tap [SCOPE] for 2x Red-Dot / 4x AWM Sniper! Tap top-right box to swap/reload.",
            "\u2022 GLOO WALL SHIELD: Tap [GLOO] to deploy a 3D crystal cover wall (blocks bullets & climbable!).",
            "\u2022 VEHICLES & HOUSES: Climb stairs to 2nd floors & roofs, or tap [DRIVE] near Jeeps & Pickups!"
        };
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setTextSize(u * 0.027f);
        tp.setColor(Color.rgb(224, 236, 250));
        for (int i = 0; i < lines.length; i++) {
            c.drawText(lines[i], w * 0.14f, h * (0.28f + i * 0.082f), tp);
        }

        rBackLobby.set(w * 0.36f, h * 0.78f, w * 0.64f, h * 0.885f);
        fillRound(c, rBackLobby, u * 0.024f, Color.rgb(245, 176, 28), Color.rgb(255, 236, 155), u * 0.004f);
        drawCenteredText(c, "BACK TO LOBBY", rBackLobby, u * 0.032f, Color.rgb(20, 16, 8));
    }

    // ================================================================ IN-GAME PRO FREE FIRE HUD
    private void drawPlayingHud(Canvas c, int w, int h) {
        float u = Math.min(w, h);

        // 1. 4x AWM Sniper Full-Screen Scope Reticle Overlay!
        boolean sniperScope = (gs.currentWeapon == GameState.W_AWM && gs.scopeBlend > 0.55f);
        if (sniperScope) {
            drawSniperScopeOverlay(c, w, h, u);
        }

        // 2. Hurt / Safe-Zone / Pickup Screen Edge Flashes
        if (gs.hurtFlashTimer > 0f || gs.outsideZone) {
            int a = gs.hurtFlashTimer > 0f ? (int) (Math.min(1f, gs.hurtFlashTimer / 0.28f) * 105f) : 45;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(u * 0.07f);
            p.setColor(gs.outsideZone && gs.hurtFlashTimer <= 0f
                    ? Color.argb(65, 45, 150, 255) : Color.argb(a, 245, 28, 32));
            c.drawRect(0, 0, w, h, p);
        }
        if (gs.pickupFlashTimer > 0f) {
            int a = (int) ((gs.pickupFlashTimer / 0.35f) * 55f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(a, 80, 245, 175));
            c.drawRect(0, 0, w, h, p);
        }

        // 3. Center Crosshair + Hitmarker (turns RED on Headshot just like Free Fire!)
        if (!sniperScope && gs.drivingVehicle == null) {
            drawCrosshair(c, w * 0.5f, h * 0.46f, u);
        }

        // 4. Top-Left Open-World Minimap Radar (with Safe Zone ring, Houses, Vehicles & Enemies!)
        drawMinimap(c, w, h, u);

        // 5. Top-Center Match Scoreboard (ALIVE / KILLS / CLASH SCORE) + compass ribbon
        drawTopMatchBar(c, w, h, u);
        if (!sniperScope) drawCompass(c, w, h, u);
        drawDamageNumbers(c, w, h, u);
        drawStreakBanner(c, w, h, u);

        // 6. Top-Right Free Fire Weapon Card + Quick Weapon Slots + Reload + TPP/FPP + Pause!
        drawTopRightWeaponCluster(c, w, h, u);

        // 7. Bottom-Center HP + Vest Lv + Helmet Lv Bar!
        drawBottomHealthAndArmor(c, w, h, u);

        // 8. Touch Action Controls (Joystick, Sprint, Left+Right Fire, Scope, Jump, Crouch, Gloo, Medkit, Drive)
        drawTouchControls(c, w, h, u);

        // 9. Kill-Feed & Announcement Banners
        if (gs.killFeedTimer > 0f && gs.killFeedText.length() > 0) {
            float a = Math.min(1f, gs.killFeedTimer * 1.6f);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(u * 0.032f);
            tp.setColor(Color.argb((int) (250 * a), 255, 212, 52));
            c.drawText(gs.killFeedText, w * 0.5f, h * 0.24f, tp);
        }
        if (gs.bannerTimer > 0f && gs.bannerText.length() > 0) {
            float a = Math.min(1f, gs.bannerTimer * 1.5f);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(u * 0.036f);
            tp.setColor(Color.argb((int) (245 * a), 255, 255, 255));
            c.drawText(gs.bannerText, w * 0.5f, h * 0.185f, tp);
        }
    }

    private void drawSniperScopeOverlay(Canvas c, int w, int h, float u) {
        float cx = w * 0.5f, cy = h * 0.48f;
        float rad = u * 0.41f;

        // Dark scope vignette outside circular lens
        p.setStyle(Paint.Style.STROKE);
        float stroke = Math.max(w, h);
        p.setStrokeWidth(stroke);
        p.setColor(Color.argb(232, 6, 8, 12));
        c.drawCircle(cx, cy, rad + stroke * 0.5f, p);

        // Crisp 4x lens rim + mil-dot sniper crosshairs!
        p.setStrokeWidth(u * 0.006f);
        p.setColor(Color.rgb(35, 42, 52));
        c.drawCircle(cx, cy, rad, p);

        p.setStrokeWidth(u * 0.0025f);
        p.setColor(Color.argb(220, 20, 24, 28));
        c.drawLine(cx - rad, cy, cx + rad, cy, p);
        c.drawLine(cx, cy - rad, cx, cy + rad, p);
        for (int m = -3; m <= 3; m++) {
            if (m == 0) continue;
            float off = m * rad * 0.18f;
            c.drawLine(cx + off, cy - u * 0.012f, cx + off, cy + u * 0.012f, p);
            c.drawLine(cx - u * 0.012f, cy + off, cx + u * 0.012f, cy + off, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(255, 48, 48));
        c.drawCircle(cx, cy, u * 0.006f, p);
    }

    private void drawCrosshair(Canvas c, float cx, float cy, float u) {
        float spread = u * (gs.scoped ? 0.011f : 0.022f) + gs.weaponRecoil * u * 0.020f;
        float len = u * 0.017f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.0038f);
        // Free Fire signature: crosshair turns bright crimson when aimed near enemy / on hit!
        p.setColor(gs.hitMarkerTimer > 0f ? Color.rgb(255, 58, 52) : Color.argb(235, 255, 255, 255));

        c.drawLine(cx - spread - len, cy, cx - spread, cy, p);
        c.drawLine(cx + spread, cy, cx + spread + len, cy, p);
        c.drawLine(cx, cy - spread - len, cx, cy - spread, p);
        c.drawLine(cx, cy + spread, cx, cy + spread + len, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy, u * 0.0035f, p);

        if (gs.hitMarkerTimer > 0f) {
            float d0 = u * 0.012f, d1 = u * 0.030f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(u * 0.0045f);
            p.setColor(gs.lastHitHeadshot ? Color.rgb(255, 44, 44) : Color.rgb(255, 214, 58));
            c.drawLine(cx - d1, cy - d1, cx - d0, cy - d0, p);
            c.drawLine(cx + d0, cy - d0, cx + d1, cy - d1, p);
            c.drawLine(cx - d1, cy + d1, cx - d0, cy + d0, p);
            c.drawLine(cx + d0, cy + d0, cx + d1, cy + d1, p);
        }
    }

    private void drawMinimap(Canvas c, int w, int h, float u) {
        float mapS = u * 0.235f;
        float mx0 = w * 0.018f, my0 = h * 0.028f;
        rf.set(mx0, my0, mx0 + mapS, my0 + mapS);
        fillRound(c, rf, u * 0.018f, Color.argb(175, 14, 24, 20), Color.argb(190, 210, 225, 240), u * 0.003f);

        float scale = (mapS - 8f) / gs.map.worldSize;
        float ox = mx0 + 4f, oy = my0 + 4f;

        // Roads on radar
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(140, 95, 102, 112));
        for (int i = 0; i < gs.map.roads.size(); i++) {
            Level.RoadRect rr = gs.map.roads.get(i);
            c.drawRect(ox + rr.x0 * scale, oy + rr.z0 * scale, ox + rr.x1 * scale, oy + rr.z1 * scale, p);
        }
        // Houses / Slabs on radar
        p.setColor(Color.argb(185, 205, 182, 140));
        for (int i = 0; i < gs.map.slabs.size(); i++) {
            Level.FloorSlab sl = gs.map.slabs.get(i);
            c.drawRect(ox + sl.x0 * scale, oy + sl.z0 * scale, ox + sl.x1 * scale, oy + sl.z1 * scale, p);
        }

        // Safe Zone Circle in Classic BR!
        if (gs.gameMode == Level.MODE_CLASSIC_BR) {
            c.save();
            c.clipRect(rf);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(u * 0.0035f);
            p.setColor(Color.rgb(65, 185, 255));
            c.drawCircle(ox + gs.zoneCenterX * scale, oy + gs.zoneCenterZ * scale, gs.zoneRadius * scale, p);
            c.restore();
        }

        // Vehicles (cyan-gold squares)
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(64, 220, 255));
        for (int i = 0; i < gs.vehicles.size(); i++) {
            GameState.Vehicle v = gs.vehicles.get(i);
            c.drawCircle(ox + v.x * scale, oy + v.z * scale, u * 0.006f, p);
        }
        // Enemies (red dots)
        p.setColor(Color.rgb(255, 68, 68));
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.alive) continue;
            c.drawCircle(ox + e.x * scale, oy + e.z * scale, u * 0.0055f, p);
        }
        // Player arrow + facing ray!
        float px = ox + gs.posX * scale, pz = oy + gs.posZ * scale;
        p.setColor(Color.rgb(255, 214, 46));
        c.drawCircle(px, pz, u * 0.007f, p);
        p.setStrokeWidth(u * 0.0035f);
        c.drawLine(px, pz, px + (float) Math.sin(gs.yaw) * u * 0.022f,
                   pz + (float) Math.cos(gs.yaw) * u * 0.022f, p);
    }

    private void drawTopMatchBar(Canvas c, int w, int h, float u) {
        rf.set(w * 0.34f, h * 0.025f, w * 0.64f, h * 0.105f);
        fillRound(c, rf, u * 0.018f, Color.argb(170, 10, 16, 26), Color.argb(145, 255, 200, 48), u * 0.0028f);

        String txt;
        if (gs.gameMode == Level.MODE_CLASSIC_BR) {
            txt = "ALIVE  " + gs.brAlive + "    \u2022    KILLS  " + gs.kills;
        } else if (gs.gameMode == Level.MODE_CLASH_TDM) {
            txt = "YOU  " + gs.kills + "   :   " + gs.tdmEnemyScore + "  SQUAD";
        } else {
            txt = "WAVE  " + gs.wave + "    \u2022    KILLS  " + gs.kills;
        }
        drawCenteredText(c, txt, rf, u * 0.028f, Color.WHITE);
    }

    private void drawTopRightWeaponCluster(Canvas c, int w, int h, float u) {
        // Pause [II] & Camera [TPP/FPP] buttons
        rPause.set(w * 0.932f, h * 0.026f, w * 0.984f, h * 0.106f);
        fillRound(c, rPause, u * 0.016f, Color.argb(175, 14, 20, 32), Color.argb(150, 190, 210, 235), u * 0.0025f);
        drawCenteredText(c, "II", rPause, u * 0.028f, Color.WHITE);

        rCamMode.set(w * 0.655f, h * 0.026f, w * 0.742f, h * 0.106f);
        fillRound(c, rCamMode, u * 0.016f,
                gs.thirdPerson ? Color.argb(195, 26, 52, 84) : Color.argb(180, 20, 28, 42),
                Color.rgb(98, 202, 255), u * 0.003f);
        drawCenteredText(c, gs.thirdPerson ? "TPP" : "FPP", rCamMode, u * 0.026f, Color.rgb(215, 242, 255));

        // Signature Free Fire Top-Right Weapon Card + [R] Reload!
        rWeaponCard.set(w * 0.752f, h * 0.026f, w * 0.922f, h * 0.135f);
        fillRound(c, rWeaponCard, u * 0.018f, Color.argb(185, 14, 20, 32), Color.rgb(255, 198, 38), u * 0.0035f);

        int cw = gs.currentWeapon;
        if (wpnIcons[cw] != null) {
            float ih = rWeaponCard.height() * 0.62f;
            float iw = ih * 2.4f;
            dst.set(rWeaponCard.right - iw - u * 0.050f, rWeaponCard.top + u * 0.006f,
                    rWeaponCard.right - u * 0.050f, rWeaponCard.top + u * 0.006f + ih);
            bp.setAlpha(240);
            c.drawBitmap(wpnIcons[cw], null, dst, bp);
        }
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setTextSize(u * 0.024f);
        tp.setColor(Color.rgb(255, 208, 48));
        c.drawText(GameState.WEAPON_NAMES[cw], rWeaponCard.left + u * 0.018f, rWeaponCard.top + u * 0.038f, tp);

        String ammoStr = gs.reloading ? "RELOADING..."
                : (cw == GameState.W_USP ? (gs.magAmmo[cw] + " / \u221E") : (gs.magAmmo[cw] + " / " + gs.reserveAmmo[cw]));
        tp.setTextSize(u * 0.030f);
        tp.setColor(gs.magAmmo[cw] == 0 ? Color.rgb(255, 90, 82) : Color.WHITE);
        c.drawText(ammoStr, rWeaponCard.left + u * 0.018f, rWeaponCard.bottom - u * 0.020f, tp);

        // Quick Reload [R] pill right next to weapon card
        rReloadBtn.set(w * 0.875f, h * 0.072f, w * 0.918f, h * 0.130f);
        fillRound(c, rReloadBtn, u * 0.012f, Color.argb(210, 42, 56, 78), Color.rgb(255, 208, 64), u * 0.0025f);
        drawCenteredText(c, "R", rReloadBtn, u * 0.024f, Color.rgb(255, 224, 96));

        // 5 Quick Weapon Slot Pills right under weapon card!
        float sw = (w * 0.232f) / 5f;
        for (int i = 0; i < 5; i++) {
            float sx0 = w * 0.752f + i * sw;
            rSlotPills[i].set(sx0, h * 0.145f, sx0 + sw - u * 0.006f, h * 0.205f);
            boolean own = gs.owned[i];
            boolean cur = (cw == i);
            int bg = cur ? Color.argb(220, 245, 178, 24) : (own ? Color.argb(165, 20, 30, 46) : Color.argb(85, 12, 16, 24));
            int br = cur ? Color.WHITE : Color.argb(own ? 150 : 55, 160, 185, 215);
            fillRound(c, rSlotPills[i], u * 0.010f, bg, br, u * 0.002f);
            String shortLbl = (i == 0 ? "G18" : (i == 1 ? "SG" : (i == 2 ? "MP40" : (i == 3 ? "SCAR" : "AWM"))));
            drawCenteredText(c, shortLbl, rSlotPills[i], u * 0.019f,
                    cur ? Color.rgb(20, 16, 8) : (own ? Color.WHITE : Color.argb(95, 170, 180, 195)));
        }
    }

    private void drawBottomHealthAndArmor(Canvas c, int w, int h, float u) {
        // Free Fire Bottom-Center HP Bar + Vest & Helmet Badges!
        float bw = w * 0.28f, bh = h * 0.052f;
        float bx = (w - bw) * 0.5f, by = h * 0.915f;
        rf.set(bx, by, bx + bw, by + bh);
        fillRound(c, rf, u * 0.015f, Color.argb(185, 10, 16, 26), Color.argb(175, 220, 232, 248), u * 0.0028f);

        float frac = Math.max(0f, Math.min(1f, gs.hp / (float) gs.maxHp));
        RectF fill = new RectF(bx + 3f, by + 3f, bx + 3f + (bw - 6f) * frac, by + bh - 3f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(gs.hp > 40 ? Color.rgb(245, 248, 252) : Color.rgb(255, 68, 64));
        c.drawRoundRect(fill, u * 0.012f, u * 0.012f, p);

        drawCenteredText(c, "HP  " + gs.hp + " / " + gs.maxHp, rf, u * 0.024f,
                frac > 0.45f ? Color.rgb(18, 24, 34) : Color.rgb(255, 225, 95));

        // Armor badges above HP bar
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(u * 0.021f);
        tp.setColor(Color.rgb(145, 224, 255));
        String armTxt = "VEST Lv." + gs.vestLevel + "   \u2022   HELM Lv." + gs.helmetLevel;
        if (gs.drivingVehicle != null) {
            int kmh = Math.round(Math.abs(gs.drivingVehicle.speed) * 3.6f);
            armTxt = "SPEED: " + kmh + " KM/H   \u2022   VEHICLE HP " + Math.round(gs.drivingVehicle.hp);
        }
        c.drawText(armTxt, w * 0.5f, by - u * 0.014f, tp);
    }

    private void drawTouchControls(Canvas c, int w, int h, float u) {
        // ---- Left Movement Joystick ----
        float defJx = w * 0.145f, defJy = h * 0.745f;
        joyRadius = u * 0.125f;
        float cx = (movePtr != -1) ? joyCenterX : defJx;
        float cy = (movePtr != -1) ? joyCenterY : defJy;
        float kx = (movePtr != -1) ? joyKnobX : defJx;
        float ky = (movePtr != -1) ? joyKnobY : defJy;

        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(72, 16, 24, 38));
        c.drawCircle(cx, cy, joyRadius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.004f);
        p.setColor(Color.argb(155, 225, 238, 255));
        c.drawCircle(cx, cy, joyRadius, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(215, 255, 204, 46));
        c.drawCircle(kx, ky, joyRadius * 0.40f, p);

        // Contextual [DRIVE / EXIT] Button (glows green when near/inside Jeep or Pickup!)
        if (gs.drivingVehicle != null || gs.nearbyVehicle != null) {
            rDriveBtn.set(w * 0.42f, h * 0.74f, w * 0.58f, h * 0.855f);
            boolean driving = (gs.drivingVehicle != null);
            fillRound(c, rDriveBtn, u * 0.022f,
                    driving ? Color.argb(220, 195, 48, 38) : Color.argb(225, 24, 168, 92),
                    Color.WHITE, u * 0.004f);
            if (icDrive != null) {
                float ir = rDriveBtn.height() * 0.42f;
                dst.set(rDriveBtn.left + u * 0.012f, rDriveBtn.centerY() - ir, rDriveBtn.left + u * 0.012f + ir * 2f, rDriveBtn.centerY() + ir);
                c.drawBitmap(icDrive, null, dst, bp);
                rf.set(rDriveBtn.left + ir * 2f + u * 0.01f, rDriveBtn.top, rDriveBtn.right, rDriveBtn.bottom);
                drawCenteredText(c, driving ? "EXIT" : "DRIVE", rf, u * 0.030f, Color.WHITE);
            } else {
                drawCenteredText(c, driving ? "EXIT VEHICLE" : "DRIVE 4x4", rDriveBtn, u * 0.028f, Color.WHITE);
            }
        } else {
            rDriveBtn.set(0, 0, 0, 0);
        }

        if (gs.drivingVehicle != null) return; // Clean driving view while behind the wheel!

        // ---- [RUN >>] Auto-Sprint Lock above Joystick ----
        drawIconBtn(c, rSprintBtn, w * 0.078f, h * 0.495f, u * 0.055f, icSprint, gs.sprintLocked, "RUN", null, u);

        // ---- Upper-Left Claw [FIRE] Button ----
        drawIconBtn(c, rLeftFire, w * 0.205f, h * 0.435f, u * 0.058f, icFire, leftFirePtr != -1, "", null, u);

        // ---- Medkit & Signature Cyan Gloo Wall Buttons ----
        drawIconBtn(c, rMedkitBtn, w * 0.305f, h * 0.865f, u * 0.054f, icMedkit, gs.healCd > 0f, "HEAL",
                String.valueOf(gs.medkitCount), u);
        drawIconBtn(c, rGlooBtn, w * 0.295f, h * 0.675f, u * 0.068f, icGloo, false, "GLOO WALL",
                String.valueOf(gs.glooCount), u);

        // ---- Right-Side Combat Arc: Main FIRE + SCOPE + JUMP + CROUCH ----
        drawIconBtn(c, rRightFire, w * 0.835f, h * 0.725f, u * 0.100f, icFire, rightFirePtr != -1, "", null, u);
        String scopeLbl = gs.currentWeapon == GameState.W_AWM ? "SCOPE 4x"
                : (gs.currentWeapon == GameState.W_SCAR ? "SCOPE 2x" : "AIM");
        drawIconBtn(c, rScopeBtn, w * 0.915f, h * 0.445f, u * 0.058f, icScope, gs.scoped, scopeLbl, null, u);
        drawIconBtn(c, rJumpBtn, w * 0.930f, h * 0.632f, u * 0.058f, icJump, !gs.onGround, "JUMP", null, u);
        drawIconBtn(c, rCrouchBtn, w * 0.715f, h * 0.872f, u * 0.056f, icCrouch, gs.crouching, "CROUCH", null, u);
    }

    private void drawRoundBtn(Canvas c, RectF outRect, float cx, float cy, float rad,
                              int fillCol, int strokeCol, String label, float textSize) {
        outRect.set(cx - rad, cy - rad, cx + rad, cy + rad);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fillCol);
        c.drawCircle(cx, cy, rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(rad * 0.065f);
        p.setColor(strokeCol);
        c.drawCircle(cx, cy, rad, p);
        drawCenteredText(c, label, outRect, textSize, Color.WHITE);
    }

    // ================================================================ PAUSE & BOOYAH / END MODALS
    private void drawPauseModal(Canvas c, int w, int h) {
        c.drawColor(Color.argb(175, 6, 10, 18));
        float u = Math.min(w, h);
        rf.set(w * 0.27f, h * 0.16f, w * 0.73f, h * 0.84f);
        fillRound(c, rf, u * 0.03f, Color.argb(240, 14, 22, 36), Color.rgb(255, 198, 42), u * 0.004f);

        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(u * 0.052f);
        tp.setColor(Color.rgb(255, 208, 48));
        c.drawText("PAUSED", w * 0.5f, h * 0.28f, tp);

        rResume.set(w * 0.34f, h * 0.36f, w * 0.66f, h * 0.475f);
        fillRound(c, rResume, u * 0.022f, Color.rgb(245, 178, 24), Color.WHITE, u * 0.0035f);
        drawCenteredText(c, "RESUME", rResume, u * 0.034f, Color.rgb(20, 16, 8));

        rRestart.set(w * 0.34f, h * 0.515f, w * 0.66f, h * 0.63f);
        fillRound(c, rRestart, u * 0.022f, Color.rgb(28, 92, 168), Color.rgb(125, 204, 255), u * 0.003f);
        drawCenteredText(c, "RESTART MATCH", rRestart, u * 0.030f, Color.WHITE);

        rQuitLobby.set(w * 0.34f, h * 0.67f, w * 0.66f, h * 0.785f);
        fillRound(c, rQuitLobby, u * 0.022f, Color.rgb(42, 50, 66), Color.rgb(165, 180, 205), u * 0.003f);
        drawCenteredText(c, "EXIT TO LOBBY", rQuitLobby, u * 0.030f, Color.WHITE);
    }

    private void drawEndScreen(Canvas c, int w, int h, boolean booyah) {
        c.drawColor(booyah ? Color.argb(175, 18, 14, 4) : Color.argb(185, 16, 6, 10));
        float u = Math.min(w, h);
        rf.set(w * 0.22f, h * 0.13f, w * 0.78f, h * 0.87f);
        fillRound(c, rf, u * 0.032f, Color.argb(242, 14, 20, 32),
                booyah ? Color.rgb(255, 204, 36) : Color.rgb(245, 68, 68), u * 0.005f);

        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(u * 0.075f);
        tp.setColor(booyah ? Color.rgb(255, 208, 38) : Color.rgb(255, 78, 78));
        c.drawText(booyah ? "BOOYAH!" : "ELIMINATED", w * 0.5f, h * 0.285f, tp);

        tp.setTextSize(u * 0.030f);
        tp.setColor(Color.rgb(220, 234, 252));
        c.drawText("KILLS: " + gs.kills + "    \u2022    HEADSHOTS: " + gs.headshots
                + "    \u2022    SCORE: " + gs.score, w * 0.5f, h * 0.41f, tp);

        tp.setTextSize(u * 0.026f);
        tp.setColor(Color.rgb(255, 214, 72));
        c.drawText("BEST RECORD: " + gs.highScore, w * 0.5f, h * 0.49f, tp);

        rRestart.set(w * 0.28f, h * 0.62f, w * 0.485f, h * 0.775f);
        fillRound(c, rRestart, u * 0.024f, Color.rgb(248, 178, 24), Color.WHITE, u * 0.004f);
        drawCenteredText(c, "PLAY AGAIN", rRestart, u * 0.032f, Color.rgb(20, 16, 8));

        rQuitLobby.set(w * 0.515f, h * 0.62f, w * 0.72f, h * 0.775f);
        fillRound(c, rQuitLobby, u * 0.024f, Color.rgb(34, 46, 66), Color.rgb(155, 188, 225), u * 0.0035f);
        drawCenteredText(c, "MAIN LOBBY", rQuitLobby, u * 0.032f, Color.WHITE);
    }

    private void fillRound(Canvas c, RectF r, float rad, int fillCol, int strokeCol, float strokeW) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(fillCol);
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(strokeW);
        p.setColor(strokeCol);
        c.drawRoundRect(r, rad, rad, p);
    }

    private void drawCenteredText(Canvas c, String text, RectF r, float size, int color) {
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(size);
        tp.setColor(color);
        Paint.FontMetrics fm = tp.getFontMetrics();
        float cy = r.centerY() - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(text, r.centerX(), cy, tp);
    }

    // ================================================================ MULTI-TOUCH INPUT HANDLER
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int idx = ev.getActionIndex();
        int pid = ev.getPointerId(idx);
        float x = ev.getX(idx), y = ev.getY(idx);

        synchronized (gs) {
            if (gs.screen == GameState.SCREEN_LOBBY) {
                if (action == MotionEvent.ACTION_DOWN) {
                    for (int i = 0; i < 3; i++) {
                        if (rModeCards[i].contains(x, y)) {
                            gs.selectMode(i);
                            gs.sound.playPickup();
                            invalidate();
                            return true;
                        }
                    }
                    if (rStartMatch.contains(x, y)) {
                        resetPointers();
                        gs.startNewGame();
                        invalidate();
                        return true;
                    }
                    if (rHowTo.contains(x, y)) {
                        gs.screen = GameState.SCREEN_HOWTO;
                        invalidate();
                        return true;
                    }
                    if (rSoundBtn.contains(x, y)) {
                        gs.sound.setEnabled(!gs.sound.isEnabled());
                        invalidate();
                        return true;
                    }
                }
                return true;
            }

            if (gs.screen == GameState.SCREEN_HOWTO) {
                if (action == MotionEvent.ACTION_DOWN && rBackLobby.contains(x, y)) {
                    gs.screen = GameState.SCREEN_LOBBY;
                    invalidate();
                }
                return true;
            }

            if (gs.screen == GameState.SCREEN_PAUSED) {
                if (action == MotionEvent.ACTION_DOWN) {
                    if (rResume.contains(x, y)) gs.screen = GameState.SCREEN_PLAYING;
                    else if (rRestart.contains(x, y)) { resetPointers(); gs.startNewGame(); }
                    else if (rQuitLobby.contains(x, y)) { resetPointers(); gs.screen = GameState.SCREEN_LOBBY; }
                    invalidate();
                }
                return true;
            }

            if (gs.screen == GameState.SCREEN_GAMEOVER || gs.screen == GameState.SCREEN_VICTORY) {
                if (action == MotionEvent.ACTION_DOWN) {
                    if (rRestart.contains(x, y)) { resetPointers(); gs.startNewGame(); }
                    else if (rQuitLobby.contains(x, y)) { resetPointers(); gs.screen = GameState.SCREEN_LOBBY; }
                    invalidate();
                }
                return true;
            }

            // ---- ACTIVE GAMEPLAY MULTI-TOUCH ----
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (rPause.contains(x, y)) {
                        resetPointers();
                        gs.screen = GameState.SCREEN_PAUSED;
                        return true;
                    }
                    if (rCamMode.contains(x, y)) {
                        gs.toggleCameraMode();
                        return true;
                    }
                    if (rDriveBtn.width() > 0 && rDriveBtn.contains(x, y)) {
                        gs.toggleDrive();
                        return true;
                    }
                    if (rReloadBtn.contains(x, y)) {
                        gs.reload();
                        return true;
                    }
                    if (rWeaponCard.contains(x, y)) {
                        gs.cycleNextWeapon();
                        return true;
                    }
                    for (int s = 0; s < 5; s++) {
                        if (rSlotPills[s].contains(x, y)) {
                            gs.selectWeapon(s);
                            return true;
                        }
                    }

                    if (gs.drivingVehicle == null) {
                        if (rSprintBtn.contains(x, y)) { gs.toggleSprintLock(); return true; }
                        if (rScopeBtn.contains(x, y))  { gs.toggleScope();      return true; }
                        if (rJumpBtn.contains(x, y))   { gs.jump();             return true; }
                        if (rCrouchBtn.contains(x, y)) { gs.toggleCrouch();     return true; }
                        if (rGlooBtn.contains(x, y))   { gs.deployGlooWall();   return true; }
                        if (rMedkitBtn.contains(x, y)) { gs.useMedkit();        return true; }

                        if (rRightFire.contains(x, y) && rightFirePtr == -1) {
                            rightFirePtr = pid;
                            lastFireX = x; lastFireY = y;
                            gs.fireHeld = true;
                            return true;
                        }
                        if (rLeftFire.contains(x, y) && leftFirePtr == -1) {
                            leftFirePtr = pid;
                            gs.fireHeld = true;
                            return true;
                        }
                    }

                    // Bottom-left quadrant = Floating Movement Joystick!
                    if (x < getWidth() * 0.42f && y > getHeight() * 0.46f && movePtr == -1) {
                        movePtr = pid;
                        joyCenterX = x; joyCenterY = y;
                        joyKnobX = x;   joyKnobY = y;
                        gs.moveJoyX = 0f; gs.moveJoyY = 0f;
                        return true;
                    }

                    // Otherwise: smooth Free-Look Camera rotation!
                    if (lookPtr == -1) {
                        lookPtr = pid;
                        lastLookX = x; lastLookY = y;
                    }
                    break;
                }

                case MotionEvent.ACTION_MOVE: {
                    int cnt = ev.getPointerCount();
                    for (int i = 0; i < cnt; i++) {
                        int id = ev.getPointerId(i);
                        float mx = ev.getX(i), my = ev.getY(i);
                        if (id == movePtr) {
                            float dx = mx - joyCenterX, dy = my - joyCenterY;
                            float dist = (float) Math.sqrt(dx * dx + dy * dy);
                            float maxR = Math.max(24f, joyRadius);
                            if (dist > maxR) {
                                dx = dx / dist * maxR;
                                dy = dy / dist * maxR;
                            }
                            joyKnobX = joyCenterX + dx;
                            joyKnobY = joyCenterY + dy;
                            gs.moveJoyX = dx / maxR;
                            gs.moveJoyY = -dy / maxR;
                        } else if (id == rightFirePtr) {
                            // Free Fire Drag-Aim / Drag-Up Headshot right on the Fire button!
                            gs.addLookDelta(mx - lastFireX, my - lastFireY, true);
                            lastFireX = mx; lastFireY = my;
                        } else if (id == lookPtr) {
                            gs.addLookDelta(mx - lastLookX, my - lastLookY, false);
                            lastLookX = mx; lastLookY = my;
                        }
                    }
                    break;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (action == MotionEvent.ACTION_CANCEL) {
                        resetPointers();
                    } else {
                        if (pid == movePtr) {
                            movePtr = -1;
                            gs.moveJoyX = 0f; gs.moveJoyY = 0f;
                        }
                        if (pid == lookPtr) lookPtr = -1;
                        if (pid == rightFirePtr) rightFirePtr = -1;
                        if (pid == leftFirePtr) leftFirePtr = -1;
                        gs.fireHeld = (rightFirePtr != -1 || leftFirePtr != -1);
                    }
                    break;
                }
            }
        }
        invalidate();
        return true;
    }

    private void resetPointers() {
        movePtr = -1;
        lookPtr = -1;
        rightFirePtr = -1;
        leftFirePtr = -1;
        gs.moveJoyX = 0f;
        gs.moveJoyY = 0f;
        gs.fireHeld = false;
    }
}
