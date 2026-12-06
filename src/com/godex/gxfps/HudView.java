package com.godex.gxfps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * GX Dead Zone v6.0 HUD + menus (drawn on a Canvas above the GL view).
 * Screens: GX Studio splash, loading (tips + art), premium lobby, mode picker, settings + HUD editor,
 * LAN party lobby, in-match HUD (FF scope, full map, kill feed, air phases), Bravo Win / Oops end screens.
 * All hit-testing uses view pixels for reliable touch on every aspect ratio.
 */
public class HudView extends View {

    private final GameState gs;
    private final UiKit ui = new UiKit();
    private final Paint p = ui.p;
    private final Paint tp = ui.tp;
    private final RectF rf = new RectF();
    private final RectF rf2 = new RectF();
    private final Path path = new Path();
    private final HudLayout layout = new HudLayout();

    // ---- lobby / menu hit rects
    private final RectF rStart = new RectF(), rModeCard = new RectF(), rSettings = new RectF(), rSound = new RectF(),
            rHowTo = new RectF(), rLanTile = new RectF(), rTrainTile = new RectF(), rHudTile = new RectF(),
            rSetTile = new RectF(), rBack = new RectF(), rPlayerCard = new RectF();
    private final RectF[] rWeaponChips = new RectF[5];
    private final RectF[] rModeOpts = new RectF[4];
    private boolean modePicker = false;
    private RectF downRect = null;          // pressed-state feedback
    private int lobbyDragPtr = -1;
    private float lobbyDragX;

    // ---- settings
    private int settingsTab = 0;
    private final RectF[] rTabs = new RectF[4];
    private final RectF rSl1 = new RectF(), rSl2 = new RectF(), rName = new RectF(), rFps = new RectF(), rOpenEditor = new RectF();
    private final RectF[] rGfx = new RectF[3];
    private int sliderDrag = -1;
    private boolean hudEdit = false;
    private int editSel = HudLayout.FIRE_R;
    private int editDrag = -1;
    private float editOffX, editOffY;
    private final RectF rEdSize = new RectF(), rEdOpacity = new RectF(), rEdReset = new RectF(), rEdSave = new RectF();
    private int settingsReturn = GameState.SCREEN_LOBBY;

    // ---- LAN
    private final RectF rHostTdm = new RectF(), rHostBr = new RectF(), rLanStart = new RectF(), rLanLeave = new RectF();
    private final RectF[] rHostRows = new RectF[6];

    // ---- pause / end
    private final RectF rResume = new RectF(), rRestart = new RectF(), rQuitLobby = new RectF(), rPauseSettings = new RectF();

    // ---- in-game
    private final RectF rPause = new RectF(), rCamMode = new RectF(), rWeaponCard = new RectF(), rMinimap = new RectF(),
            rDriveBtn = new RectF(), rCrateBtn = new RectF(), rAirBtn = new RectF();
    private final RectF[] rSlotPills = new RectF[5];
    private final RectF[] rCtl = new RectF[HudLayout.COUNT];
    private boolean mapOpen = false;

    private int movePtr = -1;
    private float joyCenterX, joyCenterY, joyRadius, joyKnobX, joyKnobY;
    private boolean sprintZone = false;
    private int lookPtr = -1;
    private float lastLookX, lastLookY;
    private int rightFirePtr = -1;
    private float lastFireX, lastFireY;
    private int leftFirePtr = -1;

    // ---- art
    private final Bitmap icFire, icScope, icJump, icCrouch, icSprint, icMedkit, icDrive;
    private final Bitmap[] wpnIcons = new Bitmap[5];
    private Bitmap emblem, miniMap;
    private final Bitmap[] loadBg = new Bitmap[3];
    private Bitmap lobbyThumb;
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private final Rect srcR = new Rect();
    private final float[] projTmp = new float[4];
    private float projX, projY;
    private long lastFrameNs;
    private float fps = 60f;

    private static final String[] TIPS = {
            "Push the joystick past its edge to lock SPRINT - just like BGMI.",
            "Hold the FIRE button and drag to aim while shooting.",
            "Shield Wall rises out of the ground: deploy it, then peek and shoot.",
            "Prone in tall grass makes you very hard to spot from far away.",
            "In the plane, wait until the route is close to your target town - then JUMP.",
            "Freefall: push forward to dive faster. The chute opens automatically at 135 m.",
            "Red smoke = AIRDROP. It always holds the AWM, a Lv.3 vest and a helmet.",
            "The blue zone hurts more every phase - rotate early and use vehicles.",
            "Headshots deal double damage. Helmets reduce it.",
            "Customize every button in SETTINGS > HUD LAYOUT.",
            "LAN PARTY: everyone on the same Wi-Fi can play 4v4 or squad BR - no internet needed.",
            "Crouch while firing to tighten your spray.",
            "Driving through the zone? Vehicles absorb part of the damage you take.",
            "Training Ground has infinite ammo and every weapon - practice your recoil there."
    };

    public HudView(Context ctx, GameState gs) {
        super(ctx);
        this.gs = gs;
        android.content.res.AssetManager am = ctx.getAssets();
        icFire = GxAssets.loadBitmap(am, "ui/ic_fire.png");
        icScope = GxAssets.loadBitmap(am, "ui/ic_scope.png");
        icJump = GxAssets.loadBitmap(am, "ui/ic_jump.png");
        icCrouch = GxAssets.loadBitmap(am, "ui/ic_crouch.png");
        icSprint = GxAssets.loadBitmap(am, "ui/ic_sprint.png");
        icMedkit = GxAssets.loadBitmap(am, "ui/ic_medkit.png");
        icDrive = GxAssets.loadBitmap(am, "ui/ic_drive.png");
        for (int i = 0; i < 5; i++) wpnIcons[i] = GxAssets.loadBitmap(am, "ui/wpn_" + i + ".png");
        emblem = GxAssets.loadBitmap(am, "ui/gx_emblem.jpg");
        miniMap = loadScaled(am, "map/erangel_mini.jpg", 1);
        for (int i = 0; i < 3; i++) loadBg[i] = loadScaled(am, "ui/loading_bg_" + (i + 1) + ".jpg", 1);
        lobbyThumb = loadScaled(am, "ui/lobby_bg.jpg", 2);
        for (int i = 0; i < 5; i++) { rWeaponChips[i] = new RectF(); rSlotPills[i] = new RectF(); }
        for (int i = 0; i < 4; i++) { rModeOpts[i] = new RectF(); rTabs[i] = new RectF(); }
        for (int i = 0; i < 3; i++) rGfx[i] = new RectF();
        for (int i = 0; i < 6; i++) rHostRows[i] = new RectF();
        for (int i = 0; i < HudLayout.COUNT; i++) rCtl[i] = new RectF();
        layout.load(gs.prefs());
    }

    private static Bitmap loadScaled(android.content.res.AssetManager am, String path, int sample) {
        java.io.InputStream in = null;
        try {
            in = am.open(path);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            o.inSampleSize = sample;
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    // ================================================================ DRAW DISPATCH
    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = System.nanoTime();
        if (lastFrameNs != 0) {
            float dt = (now - lastFrameNs) / 1e9f;
            if (dt > 0f && dt < 1f) fps += (1f / dt - fps) * 0.05f;
        }
        lastFrameNs = now;

        synchronized (gs) {
            switch (gs.screen) {
                case GameState.SCREEN_SPLASH: drawSplash(c, w, h); break;
                case GameState.SCREEN_LOADING: drawLoading(c, w, h); break;
                case GameState.SCREEN_LOBBY:
                    drawLobby(c, w, h);
                    if (modePicker) drawModePicker(c, w, h);
                    break;
                case GameState.SCREEN_HOWTO: drawHowTo(c, w, h); break;
                case GameState.SCREEN_SETTINGS:
                    if (hudEdit) drawHudEditor(c, w, h); else drawSettings(c, w, h);
                    break;
                case GameState.SCREEN_LAN: drawLan(c, w, h); break;
                case GameState.SCREEN_PLAYING:
                    drawPlayingHud(c, w, h);
                    if (mapOpen) drawFullMap(c, w, h);
                    break;
                case GameState.SCREEN_PAUSED:
                    drawPlayingHud(c, w, h);
                    drawPauseModal(c, w, h);
                    break;
                case GameState.SCREEN_GAMEOVER:
                    drawEndScreen(c, w, h, false);
                    break;
                case GameState.SCREEN_VICTORY:
                    drawEndScreen(c, w, h, true);
                    break;
            }
            if (gs.showFps) ui.text(c, Math.round(fps) + " FPS", w * 0.5f, h * 0.985f, Math.min(w, h) * 0.024f, Color.rgb(140, 255, 150), Paint.Align.CENTER, false);
        }
    }

    private void drawBitmapCover(Canvas c, Bitmap b, float x0, float y0, float x1, float y1, float zoom, float panX, float panY, int alpha) {
        if (b == null) return;
        float bw = b.getWidth(), bh = b.getHeight();
        float tw = x1 - x0, th = y1 - y0;
        float sc = Math.max(tw / bw, th / bh) * zoom;
        float vw = tw / sc, vh = th / sc;
        float sx = (bw - vw) * (0.5f + panX * 0.5f), sy = (bh - vh) * (0.5f + panY * 0.5f);
        srcR.set((int) sx, (int) sy, (int) (sx + vw), (int) (sy + vh));
        dst.set(x0, y0, x1, y1);
        bp.setAlpha(alpha);
        c.drawBitmap(b, srcR, dst, bp);
        bp.setAlpha(255);
    }

    private void vignette(Canvas c, int w, int h, int strength) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(w * 0.5f, h * 0.5f, Math.max(w, h) * 0.75f,
                new int[]{Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(strength, 0, 0, 0)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    // ================================================================ SPLASH (GX Studio)
    private void drawSplash(Canvas c, int w, int h) {
        float t = gs.splashTimer, u = Math.min(w, h);
        c.drawColor(Color.BLACK);
        float fadeOut = t > 3.5f ? Math.max(0f, 1f - (t - 3.5f) / 0.7f) : 1f;
        float a = Math.min(1f, t / 1.0f) * fadeOut;
        if (emblem != null) {
            float k = 0.86f + 0.14f * (1f - (float) Math.pow(1f - Math.min(1f, t / 1.4f), 3));
            float eh = u * 0.62f * k, ew = eh * emblem.getWidth() / (float) emblem.getHeight();
            float cy = h * 0.42f;
            // glow pulse behind
            float pulse = 0.6f + 0.4f * (float) Math.sin(t * 3.2f);
            p.setShader(new RadialGradient(w * 0.5f, cy, eh * 0.55f,
                    Color.argb((int) (120 * a * pulse), 255, 140, 30), Color.argb(0, 255, 140, 30), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            dst.set(w * 0.5f - ew * 0.5f, cy - eh * 0.5f, w * 0.5f + ew * 0.5f, cy + eh * 0.5f);
            bp.setAlpha((int) (255 * a));
            c.drawBitmap(emblem, null, dst, bp);
            bp.setAlpha(255);
            // light sweep across the emblem
            if (t > 0.9f && t < 2.2f) {
                float sx = w * 0.5f - ew * 0.5f + ew * ((t - 0.9f) / 1.3f) * 1.4f - ew * 0.2f;
                p.setShader(new LinearGradient(sx - u * 0.06f, 0, sx + u * 0.06f, 0,
                        new int[]{Color.argb(0, 255, 255, 255), Color.argb(90, 255, 240, 200), Color.argb(0, 255, 255, 255)}, null, Shader.TileMode.CLAMP));
                c.drawRect(dst, p);
                p.setShader(null);
            }
        }
        float ta = Math.max(0f, Math.min(1f, (t - 1.2f) / 0.8f)) * fadeOut;
        ui.spaced(c, "GX STUDIO", w * 0.5f, h * 0.83f, u * 0.075f, u * 0.028f, Color.argb((int) (255 * ta), 255, 214, 120));
        float sa = Math.max(0f, Math.min(1f, (t - 2.0f) / 0.6f)) * fadeOut;
        ui.spaced(c, "PRESENTS", w * 0.5f, h * 0.91f, u * 0.026f, u * 0.02f, Color.argb((int) (220 * sa), 200, 210, 225));
        if (t > 1.5f) ui.text(c, "TAP TO SKIP", w * 0.97f, h * 0.96f, u * 0.022f, Color.argb((int) (120 * fadeOut), 255, 255, 255), Paint.Align.RIGHT, false);
    }

    // ================================================================ LOADING
    private void drawLoading(Canvas c, int w, int h) {
        float u = Math.min(w, h), t = gs.clock;
        Bitmap bg = loadBg[Math.abs(gs.tipIndex) % 3];
        c.drawColor(Color.BLACK);
        // slow Ken-Burns drift
        drawBitmapCover(c, bg, 0, 0, w, h, 1.08f + 0.03f * (float) Math.sin(t * 0.1f), (float) Math.sin(t * 0.07f) * 0.8f, -0.2f, 255);
        p.setShader(new LinearGradient(0, h * 0.45f, 0, h, Color.argb(0, 0, 0, 0), Color.argb(235, 4, 6, 10), Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.45f, w, h, p);
        p.setShader(new LinearGradient(0, 0, 0, h * 0.2f, Color.argb(170, 0, 0, 0), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.2f, p);
        p.setShader(null);

        // header: emblem + mode
        if (emblem != null) {
            float eh = u * 0.13f, ew = eh * emblem.getWidth() / (float) emblem.getHeight();
            dst.set(w * 0.02f, h * 0.03f, w * 0.02f + ew, h * 0.03f + eh);
            bp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN)); c.drawBitmap(emblem, null, dst, bp); bp.setXfermode(null);
        }
        String mode = Level.MODE_NAMES[Math.max(0, Math.min(Level.MODE_NAMES.length - 1, gs.gameMode))];
        String sub = gs.gameMode == Level.MODE_CLASSIC_BR ? "ERANGEL-X  \u2022  4 x 4 KM  \u2022  100 PLAYERS"
                : Level.MODE_SUBS[Math.max(0, Math.min(Level.MODE_SUBS.length - 1, gs.gameMode))];
        if (gs.lanMatch) sub = "LAN PARTY  \u2022  " + gs.lan.playerCount() + " PLAYERS  \u2022  " + sub;
        ui.text(c, mode, w * 0.97f, h * 0.09f, u * 0.05f, UiKit.GOLD, Paint.Align.RIGHT, false);
        ui.text(c, sub, w * 0.97f, h * 0.15f, u * 0.026f, UiKit.TEXT, Paint.Align.RIGHT, false);

        // tip card
        int tip = (Math.abs(gs.tipIndex) + (int) (t / 5f)) % TIPS.length;
        rf.set(w * 0.05f, h * 0.70f, w * 0.72f, h * 0.83f);
        ui.panel(c, rf, u * 0.02f, UiKit.GOLD, 0.85f);
        ui.text(c, "TIP", rf.left + u * 0.035f, rf.top + rf.height() * 0.62f, u * 0.03f, UiKit.GOLD, Paint.Align.LEFT, false);
        ui.text(c, TIPS[tip], rf.left + u * 0.11f, rf.top + rf.height() * 0.62f, u * 0.026f, UiKit.TEXT, Paint.Align.LEFT, false);

        // progress
        float prog = Math.max(0f, Math.min(1f, gs.loadProgress));
        rf.set(w * 0.05f, h * 0.895f, w * 0.95f, h * 0.905f);
        ui.bar(c, rf, prog, UiKit.GOLD, Color.argb(150, 60, 70, 90));
        float hx = rf.left + rf.width() * prog;
        p.setShader(new RadialGradient(hx, rf.centerY(), u * 0.03f, Color.argb(220, 255, 220, 120), Color.argb(0, 255, 200, 80), Shader.TileMode.CLAMP));
        c.drawCircle(hx, rf.centerY(), u * 0.03f, p);
        p.setShader(null);
        ui.text(c, gs.loadStage, w * 0.05f, h * 0.87f, u * 0.025f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        ui.text(c, Math.round(prog * 100f) + "%", w * 0.95f, h * 0.87f, u * 0.03f, Color.WHITE, Paint.Align.RIGHT, false);
        // spinner
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.006f);
        p.setColor(UiKit.GOLD);
        rf2.set(w * 0.93f - u * 0.03f, h * 0.76f - u * 0.03f, w * 0.93f + u * 0.03f, h * 0.76f + u * 0.03f);
        c.drawArc(rf2, (t * 360f) % 360f, 260f, false, p);
        ui.text(c, "GX STUDIO", w * 0.5f, h * 0.97f, u * 0.018f, Color.argb(120, 255, 255, 255), Paint.Align.CENTER, false);
    }

    // ================================================================ PREMIUM LOBBY
    private boolean pressed(RectF r) { return downRect == r; }

    private void drawLobby(Canvas c, int w, int h) {
        float u = Math.min(w, h), t = gs.clock;
        // subtle top & bottom shading so UI reads over the 3D hangar
        p.setShader(new LinearGradient(0, 0, 0, h * 0.22f, Color.argb(190, 0, 0, 0), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.22f, p);
        p.setShader(new LinearGradient(0, h * 0.7f, 0, h, Color.argb(0, 0, 0, 0), Color.argb(200, 0, 0, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.7f, w, h, p);
        p.setShader(new LinearGradient(0, 0, w * 0.3f, 0, Color.argb(150, 0, 0, 0), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w * 0.3f, h, p);
        p.setShader(null);

        // ---- player card
        rPlayerCard.set(w * 0.015f, h * 0.03f, w * 0.31f, h * 0.155f);
        ui.panel(c, rPlayerCard, u * 0.018f, UiKit.GOLD, 0.9f);
        float av = rPlayerCard.height() * 0.78f;
        float ax = rPlayerCard.left + u * 0.02f + av * 0.5f, ay = rPlayerCard.centerY();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(10, 12, 16));
        c.drawCircle(ax, ay, av * 0.5f, p);
        if (emblem != null) {
            c.save();
            path.reset();
            path.addCircle(ax, ay, av * 0.47f, Path.Direction.CW);
            c.clipPath(path);
            float eh = av * 1.25f, ew = eh * emblem.getWidth() / (float) emblem.getHeight();
            dst.set(ax - ew * 0.5f, ay - eh * 0.5f, ax + ew * 0.5f, ay + eh * 0.5f);
            c.drawBitmap(emblem, null, dst, bp);
            c.restore();
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.004f);
        p.setColor(UiKit.GOLD);
        c.drawCircle(ax, ay, av * 0.5f, p);
        int level = 1 + gs.highScore / 1500;
        float lvlFrac = (gs.highScore % 1500) / 1500f;
        float tx = ax + av * 0.5f + u * 0.02f;
        ui.text(c, gs.playerName, tx, rPlayerCard.top + rPlayerCard.height() * 0.42f, u * 0.032f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, "LV. " + level, tx, rPlayerCard.top + rPlayerCard.height() * 0.75f, u * 0.022f, UiKit.GOLD, Paint.Align.LEFT, false);
        rf.set(tx + u * 0.085f, rPlayerCard.top + rPlayerCard.height() * 0.66f, rPlayerCard.right - u * 0.025f, rPlayerCard.top + rPlayerCard.height() * 0.72f);
        ui.bar(c, rf, lvlFrac, UiKit.CYAN, Color.argb(160, 40, 50, 66));

        // ---- ticker
        rf.set(w * 0.33f, h * 0.035f, w * 0.75f, h * 0.095f);
        ui.panel(c, rf, u * 0.012f, 0, 0.75f);
        c.save();
        c.clipRect(rf);
        String tick = "NEW  \u2022  v6.0 ERANGEL-X: 4x4 KM ISLAND, 100 PLAYERS, PLANE DROP & PARACHUTES   \u2022   GX SHIELD WALL   \u2022   LAN PARTY UP TO 8 PLAYERS   \u2022   TRAINING GROUND   \u2022   CUSTOM HUD   ";
        tp.setTextSize(u * 0.024f);
        float tw = tp.measureText(tick);
        float off = (t * u * 0.08f) % tw;
        ui.text(c, tick, rf.left - off, rf.centerY() + u * 0.009f, u * 0.024f, UiKit.TEXT, Paint.Align.LEFT, false);
        ui.text(c, tick, rf.left - off + tw, rf.centerY() + u * 0.009f, u * 0.024f, UiKit.TEXT, Paint.Align.LEFT, false);
        c.restore();

        // ---- top-right icon buttons
        float ib = h * 0.095f;
        float ix = w * 0.985f - ib;
        rSettings.set(ix, h * 0.03f, ix + ib, h * 0.03f + ib);
        rSound.set(ix - ib * 1.15f, h * 0.03f, ix - ib * 0.15f, h * 0.03f + ib);
        rHowTo.set(ix - ib * 2.3f, h * 0.03f, ix - ib * 1.3f, h * 0.03f + ib);
        RectF[] ibs = {rSettings, rSound, rHowTo};
        for (int i = 0; i < 3; i++) {
            RectF r = ibs[i];
            c.save();
            if (pressed(r)) c.scale(0.92f, 0.92f, r.centerX(), r.centerY());
            ui.panel(c, r, ib * 0.22f, 0, 0.9f);
            if (i == 0) ui.iconGear(c, r.centerX(), r.centerY(), ib * 0.6f, UiKit.TEXT);
            else if (i == 1) ui.iconSound(c, r.centerX(), r.centerY(), ib * 0.62f, UiKit.TEXT, gs.sound.isEnabled());
            else ui.iconInfo(c, r.centerX(), r.centerY(), ib * 0.62f, UiKit.TEXT);
            c.restore();
        }

        // ---- left menu tiles
        String[] tl = {"LAN PARTY", "TRAINING", "CONTROLS", "SETTINGS"};
        String[] ts = {"Same Wi-Fi \u2022 up to 8", "Practice range", "Customize HUD", "Sensitivity \u2022 Graphics"};
        RectF[] tr = {rLanTile, rTrainTile, rHudTile, rSetTile};
        for (int i = 0; i < 4; i++) {
            RectF r = tr[i];
            float y0 = h * (0.215f + i * 0.142f);
            float slide = Math.max(0f, 1f - t * 2.5f + i * 0.15f);
            r.set(w * 0.015f - slide * w * 0.3f, y0, w * 0.255f - slide * w * 0.3f, y0 + h * 0.122f);
            c.save();
            if (pressed(r)) c.scale(0.96f, 0.96f, r.centerX(), r.centerY());
            ui.panel(c, r, u * 0.02f, i == 0 ? UiKit.CYAN : UiKit.GOLD, 0.92f);
            float icx = r.left + r.height() * 0.55f, icy = r.centerY();
            float is = r.height() * 0.58f;
            int col = i == 0 ? UiKit.CYAN : UiKit.GOLD;
            if (i == 0) ui.iconPeople(c, icx, icy, is, col);
            else if (i == 1) ui.iconTarget(c, icx, icy, is, col);
            else if (i == 2) ui.iconLayout(c, icx, icy, is, col);
            else ui.iconGear(c, icx, icy, is * 0.85f, col);
            ui.text(c, tl[i], r.left + r.height() * 1.05f, r.top + r.height() * 0.48f, u * 0.03f, Color.WHITE, Paint.Align.LEFT, false);
            ui.text(c, ts[i], r.left + r.height() * 1.05f, r.top + r.height() * 0.78f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
            c.restore();
        }
        ui.text(c, "BEST SCORE  " + gs.highScore, w * 0.02f, h * 0.8f, u * 0.024f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);

        // ---- loadout chips under the soldier
        float cw = w * 0.062f, chh = h * 0.085f, gap = w * 0.008f;
        float cx0 = w * 0.5f - (cw * 5 + gap * 4) * 0.5f;
        for (int i = 0; i < 5; i++) {
            RectF r = rWeaponChips[i];
            r.set(cx0 + i * (cw + gap), h * 0.885f, cx0 + i * (cw + gap) + cw, h * 0.885f + chh);
            boolean sel = gs.lobbyWeapon == i;
            ui.panel(c, r, chh * 0.2f, sel ? UiKit.GOLD : 0, sel ? 1f : 0.7f);
            if (wpnIcons[i] != null) {
                float ih = r.height() * 0.55f, iw = Math.min(r.width() * 0.9f, ih * 2.4f);
                dst.set(r.centerX() - iw * 0.5f, r.centerY() - ih * 0.5f, r.centerX() + iw * 0.5f, r.centerY() + ih * 0.5f);
                bp.setAlpha(sel ? 255 : 150);
                c.drawBitmap(wpnIcons[i], null, dst, bp);
                bp.setAlpha(255);
            }
        }
        ui.text(c, "DRAG TO ROTATE", w * 0.5f, h * 0.865f, u * 0.018f, Color.argb(150, 255, 255, 255), Paint.Align.CENTER, false);

        // ---- mode card
        rModeCard.set(w * 0.695f, h * 0.505f, w * 0.985f, h * 0.705f);
        c.save();
        if (pressed(rModeCard)) c.scale(0.97f, 0.97f, rModeCard.centerX(), rModeCard.centerY());
        ui.panel(c, rModeCard, u * 0.02f, UiKit.CYAN, 0.95f);
        Bitmap thumb = modeArt(gs.gameMode);
        if (thumb != null) {
            c.save();
            c.clipPath(ui.chamfer(rModeCard, u * 0.02f));
            drawBitmapCover(c, thumb, rModeCard.left, rModeCard.top, rModeCard.right, rModeCard.bottom, 1f, 0f, 0f, 120);
            p.setShader(new LinearGradient(rModeCard.left, 0, rModeCard.right, 0, Color.argb(225, 8, 12, 20), Color.argb(40, 8, 12, 20), Shader.TileMode.CLAMP));
            c.drawRect(rModeCard, p);
            p.setShader(null);
            c.restore();
        }
        ui.text(c, "MODE", rModeCard.left + u * 0.03f, rModeCard.top + rModeCard.height() * 0.25f, u * 0.019f, UiKit.CYAN, Paint.Align.LEFT, false);
        ui.text(c, Level.MODE_NAMES[gs.gameMode], rModeCard.left + u * 0.03f, rModeCard.top + rModeCard.height() * 0.55f, u * 0.036f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, modeSub(gs.gameMode), rModeCard.left + u * 0.03f, rModeCard.top + rModeCard.height() * 0.8f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        ui.iconArrow(c, rModeCard.right - u * 0.04f, rModeCard.centerY(), u * 0.05f, UiKit.CYAN, false);
        c.restore();

        // ---- START
        rStart.set(w * 0.695f, h * 0.74f, w * 0.985f, h * 0.935f);
        ui.goldButton(c, rStart, "START", gs.gameMode == Level.MODE_CLASSIC_BR ? "100 PLAYERS \u2022 SOLO" : "MATCHMAKING", t, pressed(rStart));
    }

    private Bitmap modeArt(int m) {
        if (m == Level.MODE_CLASSIC_BR) return loadBg[0];
        if (m == Level.MODE_CLASH_TDM) return loadBg[1];
        if (m == Level.MODE_SURVIVAL) return loadBg[2];
        return lobbyThumb;
    }

    private String modeSub(int m) {
        switch (m) {
            case Level.MODE_CLASSIC_BR: return "Erangel-X \u2022 4x4 km \u2022 100 players";
            case Level.MODE_CLASH_TDM: return "4v4 \u2022 Fast respawn \u2022 First to 20";
            case Level.MODE_SURVIVAL: return "Endless waves \u2022 Hold the town";
            default: return "Infinite ammo \u2022 All weapons";
        }
    }

    private void drawModePicker(Canvas c, int w, int h) {
        float u = Math.min(w, h), t = gs.clock;
        c.drawColor(Color.argb(238, 4, 6, 10));
        ui.spaced(c, "SELECT MODE", w * 0.5f, h * 0.13f, u * 0.05f, u * 0.01f, Color.WHITE);
        float cw = w * 0.215f, gap = w * 0.02f;
        float x0 = w * 0.5f - (cw * 4 + gap * 3) * 0.5f;
        for (int i = 0; i < 4; i++) {
            RectF r = rModeOpts[i];
            r.set(x0 + i * (cw + gap), h * 0.2f, x0 + i * (cw + gap) + cw, h * 0.82f);
            boolean sel = gs.gameMode == i;
            c.save();
            if (pressed(r)) c.scale(0.97f, 0.97f, r.centerX(), r.centerY());
            ui.panel(c, r, u * 0.03f, 0, 1f);
            c.save();
            c.clipPath(ui.chamfer(r, u * 0.03f));
            drawBitmapCover(c, modeArt(i), r.left, r.top, r.right, r.top + r.height() * 0.66f, 1.05f, 0f, 0f, 255);
            p.setShader(new LinearGradient(0, r.top + r.height() * 0.35f, 0, r.top + r.height() * 0.68f, Color.argb(0, 8, 12, 20), Color.argb(255, 10, 14, 22), Shader.TileMode.CLAMP));
            c.drawRect(r.left, r.top + r.height() * 0.35f, r.right, r.top + r.height() * 0.68f, p);
            p.setShader(null);
            c.restore();
            ui.text(c, Level.MODE_NAMES[i], r.centerX(), r.top + r.height() * 0.76f, u * 0.032f, sel ? UiKit.GOLD : Color.WHITE, Paint.Align.CENTER, false);
            ui.text(c, modeSub(i), r.centerX(), r.top + r.height() * 0.86f, u * 0.018f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            if (sel) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u * 0.006f);
                p.setColor(UiKit.GOLD);
                c.drawPath(ui.chamfer(r, u * 0.03f), p);
                ui.text(c, "SELECTED", r.centerX(), r.bottom - r.height() * 0.035f, u * 0.018f, UiKit.GOLD, Paint.Align.CENTER, false);
            }
            c.restore();
        }
        rBack.set(w * 0.02f, h * 0.04f, w * 0.13f, h * 0.13f);
        ui.darkButton(c, rBack, "BACK", UiKit.TEXT_DIM, pressed(rBack), false);
    }

    // ================================================================ HOW TO PLAY
    private void drawHowTo(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        c.drawColor(Color.argb(215, 4, 6, 10));
        ui.spaced(c, "HOW TO PLAY", w * 0.5f, h * 0.12f, u * 0.05f, u * 0.01f, UiKit.GOLD);
        String[][] rows = {
                {"MOVE", "Left joystick. Push past the edge to lock sprint (BGMI style)."},
                {"LOOK / AIM", "Drag anywhere on the right. Drag on FIRE to aim while shooting."},
                {"SCOPE", "Red-dot on SMGs, 2x on SCAR, 4x/8x FF scope on the AWM."},
                {"STANCE", "CROUCH and PRONE buttons. JUMP from prone stands you up."},
                {"SHIELD WALL", "Raises a GX Studio stone wall out of the ground in front of you."},
                {"BATTLE ROYALE", "Jump from the plane, open your chute, loot, stay in the zone."},
                {"AIRDROPS", "Follow the red smoke and tap OPEN CRATE for top-tier loot."},
                {"VEHICLES", "Walk to a car and tap DRIVE. Joystick steers, FIRE = boost."},
                {"WIN", "Last one (or last squad) standing gets BRAVO WIN!"}};
        rf.set(w * 0.12f, h * 0.18f, w * 0.88f, h * 0.84f);
        ui.panel(c, rf, u * 0.03f, UiKit.GOLD, 0.95f);
        for (int i = 0; i < rows.length; i++) {
            float y = h * (0.255f + i * 0.066f);
            ui.text(c, rows[i][0], w * 0.15f, y, u * 0.026f, UiKit.GOLD, Paint.Align.LEFT, false);
            ui.text(c, rows[i][1], w * 0.36f, y, u * 0.024f, UiKit.TEXT, Paint.Align.LEFT, false);
        }
        rBack.set(w * 0.4f, h * 0.87f, w * 0.6f, h * 0.96f);
        ui.darkButton(c, rBack, "BACK", UiKit.GOLD, pressed(rBack), true);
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


    // ================================================================ SETTINGS
    private static final float SENS_MIN = 0.3f, SENS_MAX = 2.5f;

    private void drawSettings(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        c.drawColor(Color.argb(225, 5, 8, 13));
        ui.spaced(c, "SETTINGS", w * 0.5f, h * 0.1f, u * 0.05f, u * 0.012f, Color.WHITE);
        rBack.set(w * 0.02f, h * 0.04f, w * 0.13f, h * 0.13f);
        ui.darkButton(c, rBack, "BACK", UiKit.TEXT_DIM, pressed(rBack), false);

        String[] tabs = {"SENSITIVITY", "GRAPHICS", "AUDIO", "HUD LAYOUT"};
        for (int i = 0; i < 4; i++) {
            rTabs[i].set(w * 0.04f, h * (0.2f + i * 0.13f), w * 0.27f, h * (0.2f + i * 0.13f) + h * 0.105f);
            ui.darkButton(c, rTabs[i], tabs[i], settingsTab == i ? UiKit.GOLD : UiKit.TEXT_DIM, pressed(rTabs[i]), settingsTab == i);
        }
        rf.set(w * 0.3f, h * 0.2f, w * 0.96f, h * 0.9f);
        ui.panel(c, rf, u * 0.03f, UiKit.GOLD, 0.95f);
        float L = w * 0.35f, R = w * 0.91f;
        rSl1.setEmpty(); rSl2.setEmpty(); rName.setEmpty(); rFps.setEmpty(); rOpenEditor.setEmpty();
        for (int i = 0; i < 3; i++) rGfx[i].setEmpty();
        if (settingsTab == 0) {
            rSl1.set(L, h * 0.38f, R, h * 0.392f);
            ui.slider(c, rSl1, (gs.sensCam - SENS_MIN) / (SENS_MAX - SENS_MIN), "Camera / look sensitivity", Math.round(gs.sensCam * 100) + "%");
            rSl2.set(L, h * 0.58f, R, h * 0.592f);
            ui.slider(c, rSl2, (gs.sensAds - SENS_MIN) / (SENS_MAX - SENS_MIN), "Scope (ADS) sensitivity", Math.round(gs.sensAds * 100) + "%");
            rName.set(L, h * 0.70f, L + w * 0.3f, h * 0.8f);
            ui.darkButton(c, rName, "NAME: " + gs.playerName, UiKit.CYAN, pressed(rName), false);
            ui.text(c, "tap to randomize", rName.right + w * 0.02f, rName.centerY() + u * 0.008f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        } else if (settingsTab == 1) {
            ui.text(c, "Graphics quality", L, h * 0.33f, u * 0.028f, UiKit.TEXT, Paint.Align.LEFT, false);
            String[] q = {"SMOOTH", "BALANCED", "ULTRA"};
            float gw = (R - L - w * 0.02f) / 3f;
            for (int i = 0; i < 3; i++) {
                rGfx[i].set(L + i * (gw + w * 0.01f), h * 0.37f, L + i * (gw + w * 0.01f) + gw, h * 0.47f);
                ui.darkButton(c, rGfx[i], q[i], UiKit.GOLD, pressed(rGfx[i]), gs.graphicsQuality == i);
            }
            ui.text(c, "Smooth: no shadows. Ultra: full shadows + 2K HD textures (HD textures apply on next launch).", L, h * 0.53f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
            rFps.set(L, h * 0.62f, L + w * 0.25f, h * 0.72f);
            ui.darkButton(c, rFps, "FPS COUNTER: " + (gs.showFps ? "ON" : "OFF"), UiKit.CYAN, pressed(rFps), gs.showFps);
        } else if (settingsTab == 2) {
            rSl1.set(L, h * 0.38f, R, h * 0.392f);
            ui.slider(c, rSl1, gs.musicVol, "Music volume", Math.round(gs.musicVol * 100) + "%");
            rSl2.set(L, h * 0.58f, R, h * 0.592f);
            ui.slider(c, rSl2, gs.sfxVol, "Effects volume", Math.round(gs.sfxVol * 100) + "%");
        } else {
            ui.text(c, "Move and resize every combat button.", L, h * 0.34f, u * 0.028f, UiKit.TEXT, Paint.Align.LEFT, false);
            ui.text(c, "Drag a button to move it, then use the SIZE slider.", L, h * 0.41f, u * 0.022f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
            rOpenEditor.set(L, h * 0.5f, L + w * 0.32f, h * 0.66f);
            ui.goldButton(c, rOpenEditor, "OPEN HUD EDITOR", null, gs.clock, pressed(rOpenEditor));
        }
    }

    private void drawHudEditor(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        c.drawColor(Color.argb(170, 10, 16, 24));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(Color.argb(40, 255, 255, 255));
        for (float x = 0; x < w; x += w / 24f) c.drawLine(x, 0, x, h, p);
        for (float y = 0; y < h; y += h / 12f) c.drawLine(0, y, w, y, p);
        for (int i = 0; i < HudLayout.COUNT; i++) {
            float cx = layout.x[i] * w, cy = layout.y[i] * h, r = layout.r[i] * u;
            drawControl(c, i, cx, cy, r, false, u);
            if (i == editSel) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u * 0.005f);
                p.setColor(UiKit.GOLD);
                c.drawCircle(cx, cy, r * 1.12f, p);
            }
            rCtl[i].set(cx - r, cy - r, cx + r, cy + r);
        }
        // tool bar
        rf.set(w * 0.3f, h * 0.02f, w * 0.7f, h * 0.27f);
        ui.panel(c, rf, u * 0.02f, UiKit.GOLD, 0.95f);
        ui.text(c, "EDIT: " + HudLayout.NAMES[editSel], rf.left + u * 0.03f, rf.top + rf.height() * 0.2f, u * 0.026f, UiKit.GOLD, Paint.Align.LEFT, false);
        rEdSize.set(rf.left + u * 0.03f, rf.top + rf.height() * 0.45f, rf.right - u * 0.03f, rf.top + rf.height() * 0.47f);
        ui.slider(c, rEdSize, (layout.r[editSel] - 0.03f) / 0.14f, "Size", Math.round(layout.r[editSel] * 1000) + "");
        rEdOpacity.set(rf.left + u * 0.03f, rf.top + rf.height() * 0.78f, rf.right - u * 0.03f, rf.top + rf.height() * 0.8f);
        ui.slider(c, rEdOpacity, (layout.opacity - 0.3f) / 0.7f, "Opacity (all)", Math.round(layout.opacity * 100) + "%");
        rEdReset.set(w * 0.02f, h * 0.03f, w * 0.14f, h * 0.12f);
        ui.darkButton(c, rEdReset, "RESET", UiKit.RED, pressed(rEdReset), false);
        rEdSave.set(w * 0.84f, h * 0.03f, w * 0.98f, h * 0.12f);
        ui.goldButton(c, rEdSave, "SAVE", null, gs.clock, pressed(rEdSave));
    }

    // ================================================================ LAN PARTY
    private void drawLan(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        LanSession lan = gs.lan;
        c.drawColor(Color.argb(220, 5, 8, 13));
        ui.spaced(c, "LAN PARTY", w * 0.5f, h * 0.1f, u * 0.05f, u * 0.012f, Color.WHITE);
        ui.text(c, "Same Wi-Fi / hotspot  \u2022  up to 8 players  \u2022  no internet needed", w * 0.5f, h * 0.16f, u * 0.022f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        rBack.set(w * 0.02f, h * 0.04f, w * 0.13f, h * 0.13f);
        ui.darkButton(c, rBack, "BACK", UiKit.TEXT_DIM, pressed(rBack), false);
        rf.set(w * 0.04f, h * 0.88f, w * 0.96f, h * 0.96f);
        ui.text(c, lan.status, w * 0.5f, h * 0.935f, u * 0.024f, UiKit.CYAN, Paint.Align.CENTER, false);
        rHostTdm.setEmpty(); rHostBr.setEmpty(); rLanStart.setEmpty(); rLanLeave.setEmpty();
        for (RectF r : rHostRows) r.setEmpty();

        if (!lan.active && !lan.isHost) {
            // host options
            rf.set(w * 0.04f, h * 0.22f, w * 0.42f, h * 0.84f);
            ui.panel(c, rf, u * 0.03f, UiKit.GOLD, 0.95f);
            ui.text(c, "CREATE GAME", rf.left + u * 0.04f, rf.top + u * 0.07f, u * 0.03f, UiKit.GOLD, Paint.Align.LEFT, false);
            rHostTdm.set(rf.left + u * 0.04f, rf.top + rf.height() * 0.22f, rf.right - u * 0.04f, rf.top + rf.height() * 0.47f);
            ui.goldButton(c, rHostTdm, "HOST 4v4 TDM", "ALPHA vs BRAVO \u2022 bots fill", gs.clock, pressed(rHostTdm));
            rHostBr.set(rf.left + u * 0.04f, rf.top + rf.height() * 0.58f, rf.right - u * 0.04f, rf.top + rf.height() * 0.83f);
            ui.goldButton(c, rHostBr, "HOST SQUAD BR", "Your squad vs 92+ bots", gs.clock + 0.7f, pressed(rHostBr));
            // discovered games
            rf.set(w * 0.45f, h * 0.22f, w * 0.96f, h * 0.84f);
            ui.panel(c, rf, u * 0.03f, UiKit.CYAN, 0.95f);
            ui.text(c, "GAMES NEARBY", rf.left + u * 0.04f, rf.top + u * 0.07f, u * 0.03f, UiKit.CYAN, Paint.Align.LEFT, false);
            if (lan.hosts.isEmpty()) {
                float a = 0.5f + 0.5f * (float) Math.sin(gs.clock * 3f);
                ui.text(c, "Searching...", rf.centerX(), rf.centerY(), u * 0.03f, Color.argb((int) (120 + 120 * a), 200, 220, 240), Paint.Align.CENTER, false);
            }
            for (int i = 0; i < lan.hosts.size() && i < 6; i++) {
                LanSession.HostInfo hi = lan.hosts.get(i);
                RectF r = rHostRows[i];
                r.set(rf.left + u * 0.03f, rf.top + u * 0.1f + i * h * 0.1f, rf.right - u * 0.03f, rf.top + u * 0.1f + i * h * 0.1f + h * 0.085f);
                ui.darkButton(c, r, "", UiKit.CYAN, pressed(r), true);
                ui.text(c, hi.name, r.left + u * 0.03f, r.centerY() + u * 0.01f, u * 0.026f, Color.WHITE, Paint.Align.LEFT, false);
                ui.text(c, (hi.mode == Level.MODE_CLASSIC_BR ? "SQUAD BR" : "4v4 TDM") + "   " + hi.count + "/8   JOIN \u25B8",
                        r.right - u * 0.03f, r.centerY() + u * 0.01f, u * 0.022f, UiKit.GOLD, Paint.Align.RIGHT, false);
            }
            return;
        }
        // ---- roster
        boolean br = lan.mode == Level.MODE_CLASSIC_BR;
        ui.text(c, br ? "SQUAD BATTLE ROYALE" : "4v4 TEAM DEATHMATCH", w * 0.5f, h * 0.25f, u * 0.032f, UiKit.GOLD, Paint.Align.CENTER, false);
        int cols = br ? 1 : 2;
        for (int col = 0; col < cols; col++) {
            if (br) rf.set(w * 0.3f, h * 0.3f, w * 0.7f, h * 0.82f);
            else rf.set(col == 0 ? w * 0.08f : w * 0.52f, h * 0.3f, col == 0 ? w * 0.48f : w * 0.92f, h * 0.82f);
            int accent = col == 0 ? UiKit.CYAN : UiKit.RED;
            ui.panel(c, rf, u * 0.025f, accent, 0.95f);
            ui.text(c, br ? "YOUR SQUAD" : lan.teamName(col), rf.left + u * 0.04f, rf.top + u * 0.065f, u * 0.028f, accent, Paint.Align.LEFT, false);
            int row = 0;
            if (br || lan.myTeam == col) {
                drawRosterRow(c, rf, row++, gs.playerName + "  (YOU)" + (lan.isHost ? "  \u2605 HOST" : ""), true, u);
            }
            for (int i = 0; i < lan.peers.size(); i++) {
                LanSession.Peer pr = lan.peers.get(i);
                if (!br && pr.team != col) continue;
                drawRosterRow(c, rf, row++, pr.name + (pr.id == 0 ? "  \u2605 HOST" : ""), false, u);
            }
            if (!br && col == 1) {
                int bravoHumans = row;
                for (int k = bravoHumans; k < 4; k++) drawRosterRow(c, rf, row++, "BOT (auto)", false, u);
            }
        }
        if (lan.isHost) {
            rLanStart.set(w * 0.72f, h * 0.84f, w * 0.96f, h * 0.96f);
            ui.goldButton(c, rLanStart, "START MATCH", lan.playerCount() + " / 8 players", gs.clock, pressed(rLanStart));
        }
        rLanLeave.set(w * 0.04f, h * 0.84f, w * 0.2f, h * 0.96f);
        ui.darkButton(c, rLanLeave, "LEAVE", UiKit.RED, pressed(rLanLeave), false);
    }

    private void drawRosterRow(Canvas c, RectF panel, int row, String name, boolean me, float u) {
        float y0 = panel.top + u * 0.1f + row * u * 0.085f;
        rf2.set(panel.left + u * 0.03f, y0, panel.right - u * 0.03f, y0 + u * 0.07f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(me ? Color.argb(110, 255, 196, 54) : Color.argb(90, 40, 52, 72));
        c.drawRect(rf2, p);
        ui.text(c, name, rf2.left + u * 0.02f, rf2.centerY() + u * 0.01f, u * 0.024f, me ? Color.WHITE : UiKit.TEXT, Paint.Align.LEFT, false);
    }

    // ================================================================ IN-MATCH HUD
    private boolean project(float x, float y, float z, int w, int h) {
        if (!gs.viewProjValid) return false;
        float[] m = gs.lastViewProj;
        float cxp = m[0] * x + m[4] * y + m[8] * z + m[12];
        float cyp = m[1] * x + m[5] * y + m[9] * z + m[13];
        float cwp = m[3] * x + m[7] * y + m[11] * z + m[15];
        if (cwp <= 0.05f) return false;
        projX = (cxp / cwp * 0.5f + 0.5f) * w;
        projY = (1f - (cyp / cwp * 0.5f + 0.5f)) * h;
        return projX > -50 && projX < w + 50 && projY > -50 && projY < h + 50;
    }

    private boolean scopedOverlay() {
        return gs.scopeBlend > 0.55f && (gs.currentWeapon == GameState.W_AWM || gs.currentWeapon == GameState.W_SCAR);
    }

    private void drawPlayingHud(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        boolean air = gs.airPhase != GameState.AIR_NONE;
        boolean scope = !air && scopedOverlay();
        if (scope) drawFFScope(c, w, h, u);
        else if (!air && gs.scopeBlend > 0.55f && gs.drivingVehicle == null) drawRedDot(c, w, h, u);

        if (gs.hurtFlashTimer > 0f || gs.outsideZone) {
            int a = gs.hurtFlashTimer > 0f ? (int) (Math.min(1f, gs.hurtFlashTimer / 0.28f) * 110f) : 50;
            p.setStyle(Paint.Style.FILL);
            int col = gs.outsideZone && gs.hurtFlashTimer <= 0f ? Color.rgb(45, 120, 255) : Color.rgb(230, 20, 24);
            p.setShader(new RadialGradient(w * 0.5f, h * 0.5f, Math.max(w, h) * 0.7f,
                    new int[]{Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))},
                    new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
        if (gs.pickupFlashTimer > 0f) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) ((gs.pickupFlashTimer / 0.35f) * 45f), 80, 245, 175));
            c.drawRect(0, 0, w, h, p);
        }
        if (!scope && !air && gs.drivingVehicle == null && gs.scopeBlend <= 0.55f) drawCrosshair(c, w * 0.5f, h * 0.46f, u);

        drawNameTags(c, w, h, u);
        drawMinimap(c, w, h, u);
        drawZoneInfo(c, w, h, u);
        drawTopMatchBar(c, w, h, u);
        if (!scope) drawCompass(c, w, h, u);
        drawDamageNumbers(c, w, h, u);
        drawStreakBanner(c, w, h, u);
        drawTopRightWeaponCluster(c, w, h, u);
        drawKillFeed(c, w, h, u);
        if (!air) drawBottomHealthAndArmor(c, w, h, u);
        if (air) drawAirHud(c, w, h, u);
        drawTouchControls(c, w, h, u);

        if (gs.killFeedTimer > 0f && gs.killFeedText.length() > 0) {
            float a = Math.min(1f, gs.killFeedTimer * 1.6f);
            ui.text(c, gs.killFeedText, w * 0.5f, h * 0.27f, u * 0.034f, Color.argb((int) (250 * a), 255, 212, 52), Paint.Align.CENTER, false);
        }
        if (gs.bannerTimer > 0f && gs.bannerText.length() > 0) {
            float a = Math.min(1f, gs.bannerTimer * 1.5f);
            tp.setTextSize(u * 0.03f);
            float bw = tp.measureText(gs.bannerText) + u * 0.08f;
            rf.set(w * 0.5f - bw * 0.5f, h * 0.175f, w * 0.5f + bw * 0.5f, h * 0.235f);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(rf.left, 0, rf.right, 0,
                    new int[]{Color.argb(0, 0, 0, 0), Color.argb((int) (190 * a), 8, 12, 20), Color.argb(0, 0, 0, 0)}, null, Shader.TileMode.CLAMP));
            c.drawRect(rf, p);
            p.setShader(null);
            ui.text(c, gs.bannerText, w * 0.5f, h * 0.217f, u * 0.03f, Color.argb((int) (245 * a), 255, 255, 255), Paint.Align.CENTER, false);
        }
    }

    /** Free-Fire style full-screen optic: black housing, glass tint, ranging reticle, zoom badge. */
    private void drawFFScope(Canvas c, int w, int h, float u) {
        float cx = w * 0.5f, cy = h * 0.46f;
        float rad = u * 0.47f;
        boolean awm = gs.currentWeapon == GameState.W_AWM;
        // housing
        path.reset();
        path.addRect(0, 0, w, h, Path.Direction.CW);
        path.addCircle(cx, cy, rad, Path.Direction.CCW);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(4, 5, 7));
        c.drawPath(path, p);
        // inner lens shadow + glass tint
        p.setShader(new RadialGradient(cx, cy, rad, new int[]{Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(200, 0, 0, 0)},
                new float[]{0f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(new LinearGradient(cx - rad, cy - rad, cx + rad, cy + rad,
                Color.argb(28, 120, 200, 255), Color.argb(10, 255, 220, 160), Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(null);
        // rim
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.012f);
        p.setColor(Color.rgb(28, 32, 38));
        c.drawCircle(cx, cy, rad, p);
        p.setStrokeWidth(u * 0.003f);
        p.setColor(Color.argb(120, 160, 170, 180));
        c.drawCircle(cx, cy, rad - u * 0.007f, p);
        // thick outer posts + thin centre lines
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(10, 10, 12));
        float post = u * 0.012f, gapIn = rad * 0.42f;
        c.drawRect(cx - rad, cy - post * 0.5f, cx - gapIn, cy + post * 0.5f, p);
        c.drawRect(cx + gapIn, cy - post * 0.5f, cx + rad, cy + post * 0.5f, p);
        c.drawRect(cx - post * 0.5f, cy + gapIn, cx + post * 0.5f, cy + rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.0025f);
        p.setColor(Color.argb(235, 10, 10, 12));
        c.drawLine(cx - gapIn, cy, cx + gapIn, cy, p);
        c.drawLine(cx, cy - rad, cx, cy + gapIn, p);
        // ranging ticks (bullet drop)
        for (int m = 1; m <= 4; m++) {
            float yy = cy + m * rad * 0.08f;
            float hw = u * (0.022f - m * 0.003f);
            c.drawLine(cx - hw, yy, cx + hw, yy, p);
            tp.setTextSize(u * 0.016f);
            tp.setTextAlign(Paint.Align.LEFT);
            tp.setColor(Color.argb(200, 10, 10, 12));
            c.drawText(String.valueOf(m * 100 + 100), cx + hw + u * 0.006f, yy + u * 0.005f, tp);
        }
        for (int m = -4; m <= 4; m++) {
            if (m == 0) continue;
            float xx = cx + m * rad * 0.09f;
            c.drawLine(xx, cy - u * 0.008f, xx, cy + u * 0.008f, p);
        }
        // red centre dot (glows when on target)
        p.setStyle(Paint.Style.FILL);
        p.setColor(gs.hitMarkerTimer > 0f ? Color.rgb(255, 230, 60) : Color.rgb(255, 40, 36));
        c.drawCircle(cx, cy, u * 0.0055f, p);
        // zoom badge + breath hint
        rf.set(cx - u * 0.06f, cy + rad + u * 0.015f, cx + u * 0.06f, cy + rad + u * 0.06f);
        if (rf.bottom < h) {
            ui.panel(c, rf, u * 0.01f, UiKit.GOLD, 0.9f);
            ui.text(c, awm ? "8x" : "2x", rf.centerX(), rf.centerY() + u * 0.011f, u * 0.028f, UiKit.GOLD, Paint.Align.CENTER, false);
        }
        ui.text(c, awm ? "AWM  \u2022  8x" : "SCAR  \u2022  2x", w * 0.06f, h * 0.94f, u * 0.026f, UiKit.GOLD, Paint.Align.LEFT, false);
    }

    /** Holographic red dot for SMG / pistol / shotgun ADS. */
    private void drawRedDot(Canvas c, int w, int h, float u) {
        float cx = w * 0.5f, cy = h * 0.46f, r = u * 0.11f;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, r * 1.4f, Color.argb(20, 160, 220, 255), Color.argb(0, 160, 220, 255), Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.4f, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.012f);
        p.setColor(Color.argb(200, 22, 24, 28));
        rf.set(cx - r * 1.25f, cy - r, cx + r * 1.25f, cy + r);
        c.drawRoundRect(rf, r * 0.3f, r * 0.3f, p);
        p.setStrokeWidth(u * 0.0035f);
        p.setColor(Color.argb(210, 255, 50, 40));
        c.drawCircle(cx, cy, r * 0.45f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy, u * 0.0045f, p);
    }

    private void drawNameTags(Canvas c, int w, int h, float u) {
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.alive || !(e.remote || e.friendly)) continue;
            float dx = e.x - gs.posX, dz = e.z - gs.posZ;
            float d = (float) Math.sqrt(dx * dx + dz * dz);
            if (d > (e.friendly ? 600f : 60f)) continue;
            if (!project(e.x, e.visualY + 2.15f, e.z, w, h)) continue;
            int col = e.friendly ? UiKit.CYAN : UiKit.RED;
            ui.text(c, e.name, projX, projY, u * 0.022f, col, Paint.Align.CENTER, false);
            if (e.friendly) {
                rf.set(projX - u * 0.04f, projY + u * 0.008f, projX + u * 0.04f, projY + u * 0.015f);
                ui.bar(c, rf, e.hp / Math.max(1f, e.maxHp), Color.rgb(90, 230, 120), Color.argb(150, 20, 20, 20));
                ui.text(c, Math.round(d) + "m", projX, projY + u * 0.04f, u * 0.017f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            }
        }
        // airdrop markers
        if (gs.br != null) {
            for (int i = 0; i < gs.br.drops.size(); i++) {
                BattleRoyale.Airdrop d = gs.br.drops.get(i);
                if (d.opened || !project(d.x, d.y + 2f, d.z, w, h)) continue;
                float dist = (float) Math.hypot(d.x - gs.posX, d.z - gs.posZ);
                ui.iconCrate(c, projX, projY - u * 0.02f, u * 0.035f, UiKit.RED);
                ui.text(c, Math.round(dist) + "m", projX, projY + u * 0.02f, u * 0.018f, UiKit.RED, Paint.Align.CENTER, false);
            }
        }
    }

    private float mapScaleWorld() { return gs.map.worldSize; }

    private void drawMinimap(Canvas c, int w, int h, float u) {
        float mapS = u * 0.25f;
        float mx0 = w * 0.015f, my0 = h * 0.03f;
        rMinimap.set(mx0, my0, mx0 + mapS, my0 + mapS);
        rf.set(rMinimap);
        ui.panel(c, rf, u * 0.015f, 0, 0.92f);
        c.save();
        c.clipRect(rf.left + 3, rf.top + 3, rf.right - 3, rf.bottom - 3);
        boolean big = gs.map.terrain != null && miniMap != null;
        float S = mapScaleWorld();
        float view = big ? (gs.airPhase != GameState.AIR_NONE ? 1400f : 420f) : S;
        float cxw = big ? gs.posX : S * 0.5f, czw = big ? gs.posZ : S * 0.5f;
        float scale = (mapS - 6f) / view;
        float ox = rf.centerX() - cxw * scale, oy = rf.centerY() - czw * scale;
        if (big) {
            float pxPerM = miniMap.getWidth() / S;
            float sx0 = (cxw - view * 0.5f) * pxPerM, sz0 = (czw - view * 0.5f) * pxPerM;
            srcR.set((int) sx0, (int) sz0, (int) (sx0 + view * pxPerM), (int) (sz0 + view * pxPerM));
            dst.set(rf.left + 3, rf.top + 3, rf.right - 3, rf.bottom - 3);
            c.drawBitmap(miniMap, srcR, dst, bp);
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(140, 95, 102, 112));
            for (int i = 0; i < gs.map.roads.size(); i++) {
                Level.RoadRect rr = gs.map.roads.get(i);
                c.drawRect(ox + rr.x0 * scale, oy + rr.z0 * scale, ox + rr.x1 * scale, oy + rr.z1 * scale, p);
            }
            p.setColor(Color.argb(185, 205, 182, 140));
            for (int i = 0; i < gs.map.slabs.size(); i++) {
                Level.FloorSlab sl = gs.map.slabs.get(i);
                c.drawRect(ox + sl.x0 * scale, oy + sl.z0 * scale, ox + sl.x1 * scale, oy + sl.z1 * scale, p);
            }
        }
        drawZoneCircles(c, ox, oy, scale, u);
        p.setStyle(Paint.Style.FILL);
        // teammates / remote players
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (!e.alive) continue;
            if (e.friendly) { p.setColor(UiKit.CYAN); c.drawCircle(ox + e.x * scale, oy + e.z * scale, u * 0.007f, p); }
            else if (!big || (e.muzzleFlash > 0f && Math.hypot(e.x - gs.posX, e.z - gs.posZ) < 150f)) {
                p.setColor(Color.rgb(255, 68, 68));
                c.drawCircle(ox + e.x * scale, oy + e.z * scale, u * 0.005f, p);
            }
        }
        if (gs.br != null && gs.br.planeActive) {
            BattleRoyale br = gs.br;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(u * 0.003f);
            p.setColor(Color.argb(200, 255, 255, 255));
            c.drawLine(ox + br.planeAx * scale, oy + br.planeAz * scale, ox + br.planeBx * scale, oy + br.planeBz * scale, p);
        }
        c.restore();
        // player arrow (always centred on big map)
        float px = ox + gs.posX * scale, pz = oy + gs.posZ * scale;
        drawPlayerArrow(c, px, pz, u * 0.016f, gs.yaw);
        ui.text(c, "MAP", rf.right - u * 0.008f, rf.bottom - u * 0.008f, u * 0.016f, Color.argb(170, 255, 255, 255), Paint.Align.RIGHT, false);
    }

    private void drawPlayerArrow(Canvas c, float x, float y, float s, float yaw) {
        c.save();
        c.translate(x, y);
        c.rotate((float) Math.toDegrees(-yaw) + 180f);
        path.reset();
        path.moveTo(0, -s);
        path.lineTo(s * 0.7f, s * 0.7f);
        path.lineTo(0, s * 0.35f);
        path.lineTo(-s * 0.7f, s * 0.7f);
        path.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(UiKit.GOLD);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.15f);
        p.setColor(Color.BLACK);
        c.drawPath(path, p);
        c.restore();
    }

    private void drawZoneCircles(Canvas c, float ox, float oy, float scale, float u) {
        if (gs.gameMode != Level.MODE_CLASSIC_BR) return;
        p.setStyle(Paint.Style.STROKE);
        if (gs.br != null) {
            BattleRoyale.Zone z = gs.br.zone;
            if (z.phase < 0) return;
            p.setStrokeWidth(u * 0.0035f);
            p.setColor(Color.WHITE);
            c.drawCircle(ox + z.nx * scale, oy + z.nz * scale, z.nr * scale, p);
            p.setColor(Color.rgb(60, 140, 255));
            p.setStrokeWidth(u * 0.005f);
            c.drawCircle(ox + z.cx * scale, oy + z.cz * scale, z.r * scale, p);
        } else {
            p.setStrokeWidth(u * 0.0035f);
            p.setColor(Color.rgb(65, 185, 255));
            c.drawCircle(ox + gs.zoneCenterX * scale, oy + gs.zoneCenterZ * scale, gs.zoneRadius * scale, p);
        }
    }

    private void drawZoneInfo(Canvas c, int w, int h, float u) {
        if (gs.br == null) return;
        BattleRoyale.Zone z = gs.br.zone;
        float y = rMinimap.bottom + u * 0.035f;
        String s;
        int col = Color.WHITE;
        if (z.phase < 0) s = "ZONE REVEAL IN " + fmtTime(z.timer);
        else if (z.shrinking) { s = "ZONE SHRINKING  " + fmtTime(z.timer); col = Color.rgb(120, 180, 255); }
        else s = "NEXT SHRINK  " + fmtTime(z.timer);
        rf.set(rMinimap.left, y - u * 0.028f, rMinimap.right, y + u * 0.012f);
        ui.panel(c, rf, u * 0.008f, z.shrinking ? UiKit.CYAN : 0, 0.8f);
        ui.text(c, s, rf.centerX(), y, u * 0.021f, col, Paint.Align.CENTER, false);
        if (gs.airPhase == GameState.AIR_NONE && z.phase >= 0) {
            float dx = z.nx - gs.posX, dz = z.nz - gs.posZ;
            float d = (float) Math.sqrt(dx * dx + dz * dz) - z.nr;
            if (d > 0f) ui.text(c, "\u25B6 " + Math.round(d) + " m TO SAFE ZONE", rf.centerX(), y + u * 0.035f, u * 0.02f, Color.rgb(255, 230, 120), Paint.Align.CENTER, false);
        }
    }

    private static String fmtTime(float s) {
        int t = Math.max(0, (int) Math.ceil(s));
        return (t / 60) + ":" + (t % 60 < 10 ? "0" : "") + (t % 60);
    }

    private void drawTopMatchBar(Canvas c, int w, int h, float u) {
        rf.set(w * 0.36f, h * 0.025f, w * 0.64f, h * 0.1f);
        ui.panel(c, rf, u * 0.014f, 0, 0.85f);
        if (gs.lanMatch && gs.gameMode == Level.MODE_CLASH_TDM) {
            LanSession l = gs.lan;
            int mine = l.myTeam == 0 ? l.teamScoreA : l.teamScoreB, theirs = l.myTeam == 0 ? l.teamScoreB : l.teamScoreA;
            ui.text(c, String.valueOf(mine), rf.left + rf.width() * 0.25f, rf.centerY() + u * 0.014f, u * 0.04f, UiKit.CYAN, Paint.Align.CENTER, false);
            ui.text(c, "FIRST TO " + LanSession.TDM_TARGET, rf.centerX(), rf.centerY() + u * 0.008f, u * 0.018f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            ui.text(c, String.valueOf(theirs), rf.left + rf.width() * 0.75f, rf.centerY() + u * 0.014f, u * 0.04f, UiKit.RED, Paint.Align.CENTER, false);
            return;
        }
        if (gs.gameMode == Level.MODE_CLASSIC_BR) {
            ui.text(c, String.valueOf(gs.brAlive), rf.left + rf.width() * 0.2f, rf.centerY() + u * 0.013f, u * 0.036f, Color.WHITE, Paint.Align.CENTER, false);
            ui.text(c, "ALIVE", rf.left + rf.width() * 0.38f, rf.centerY() + u * 0.009f, u * 0.018f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            ui.text(c, String.valueOf(gs.kills), rf.left + rf.width() * 0.62f, rf.centerY() + u * 0.013f, u * 0.036f, UiKit.GOLD, Paint.Align.CENTER, false);
            ui.text(c, "KILLS", rf.left + rf.width() * 0.8f, rf.centerY() + u * 0.009f, u * 0.018f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        } else if (gs.gameMode == Level.MODE_CLASH_TDM) {
            ui.text(c, "YOU  " + gs.kills + "  :  " + gs.tdmEnemyScore + "  ENEMY", rf.centerX(), rf.centerY() + u * 0.011f, u * 0.028f, Color.WHITE, Paint.Align.CENTER, false);
        } else if (gs.gameMode == Level.MODE_TRAINING) {
            ui.text(c, "TRAINING  \u2022  HITS " + gs.kills, rf.centerX(), rf.centerY() + u * 0.011f, u * 0.026f, Color.WHITE, Paint.Align.CENTER, false);
        } else {
            ui.text(c, "WAVE " + gs.wave + "   \u2022   KILLS " + gs.kills, rf.centerX(), rf.centerY() + u * 0.011f, u * 0.026f, Color.WHITE, Paint.Align.CENTER, false);
        }
    }

    private void drawKillFeed(Canvas c, int w, int h, float u) {
        if (gs.br == null) return;
        float y = h * 0.235f;
        for (int i = 0; i < gs.br.feed.size() && i < 5; i++) {
            BattleRoyale.FeedLine f = gs.br.feed.get(i);
            float a = Math.min(1f, f.life);
            tp.setTextSize(u * 0.02f);
            float tw = tp.measureText(f.text) + u * 0.04f;
            float fr = gs.airPhase != GameState.AIR_NONE ? w * 0.835f : w * 0.985f;   // clear the altitude tape
            rf.set(fr - tw, y + i * u * 0.05f, fr, y + i * u * 0.05f + u * 0.042f);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(rf.left, 0, rf.right, 0, Color.argb(0, 0, 0, 0),
                    f.player ? Color.argb((int) (190 * a), 120, 80, 10) : Color.argb((int) (170 * a), 10, 14, 22), Shader.TileMode.CLAMP));
            c.drawRect(rf, p);
            p.setShader(null);
            ui.text(c, f.text, rf.right - u * 0.015f, rf.centerY() + u * 0.007f, u * 0.02f,
                    f.player ? Color.argb((int) (255 * a), 255, 214, 80) : Color.argb((int) (240 * a), 235, 240, 250), Paint.Align.RIGHT, false);
        }
    }

    private void drawTopRightWeaponCluster(Canvas c, int w, int h, float u) {
        rPause.set(w * 0.935f, h * 0.03f, w * 0.985f, h * 0.03f + w * 0.05f * 0.95f);
        ui.panel(c, rPause, u * 0.01f, 0, 0.9f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        float pw = rPause.width() * 0.12f;
        c.drawRect(rPause.centerX() - pw * 2f, rPause.centerY() - pw * 2.4f, rPause.centerX() - pw * 0.7f, rPause.centerY() + pw * 2.4f, p);
        c.drawRect(rPause.centerX() + pw * 0.7f, rPause.centerY() - pw * 2.4f, rPause.centerX() + pw * 2f, rPause.centerY() + pw * 2.4f, p);
        rCamMode.set(w * 0.665f, h * 0.03f, w * 0.745f, h * 0.105f);
        ui.darkButton(c, rCamMode, gs.thirdPerson ? "TPP" : "FPP", UiKit.CYAN, pressed(rCamMode), true);
        if (gs.airPhase != GameState.AIR_NONE) {
            rWeaponCard.setEmpty();
            for (RectF r : rSlotPills) r.setEmpty();
            return;
        }
        rWeaponCard.set(w * 0.755f, h * 0.03f, w * 0.925f, h * 0.14f);
        ui.panel(c, rWeaponCard, u * 0.014f, UiKit.GOLD, 0.92f);
        int cw = gs.currentWeapon;
        if (wpnIcons[cw] != null) {
            float ih = rWeaponCard.height() * 0.55f, iw = ih * 2.4f;
            dst.set(rWeaponCard.right - iw - u * 0.012f, rWeaponCard.top + u * 0.008f, rWeaponCard.right - u * 0.012f, rWeaponCard.top + u * 0.008f + ih);
            c.drawBitmap(wpnIcons[cw], null, dst, bp);
        }
        ui.text(c, GameState.WEAPON_NAMES[cw], rWeaponCard.left + u * 0.018f, rWeaponCard.top + u * 0.036f, u * 0.021f, UiKit.GOLD, Paint.Align.LEFT, false);
        String ammo = gs.reloading ? "RELOADING" : (cw == GameState.W_USP ? gs.magAmmo[cw] + " / \u221E" : gs.magAmmo[cw] + " / " + gs.reserveAmmo[cw]);
        ui.text(c, ammo, rWeaponCard.left + u * 0.018f, rWeaponCard.bottom - u * 0.016f, u * 0.03f,
                gs.magAmmo[cw] == 0 ? UiKit.RED : Color.WHITE, Paint.Align.LEFT, false);
        float sw = (w * 0.23f) / 5f;
        String[] lbl = {"USP", "M1887", "MP40", "SCAR", "AWM"};
        for (int i = 0; i < 5; i++) {
            float sx0 = w * 0.755f + i * sw;
            rSlotPills[i].set(sx0, h * 0.15f, sx0 + sw - u * 0.006f, h * 0.205f);
            boolean own = gs.owned[i], cur = cw == i;
            p.setStyle(Paint.Style.FILL);
            p.setColor(cur ? Color.argb(230, 245, 178, 24) : (own ? Color.argb(175, 20, 30, 46) : Color.argb(80, 12, 16, 24)));
            c.drawPath(ui.chamfer(rSlotPills[i], u * 0.008f), p);
            ui.text(c, lbl[i], rSlotPills[i].centerX(), rSlotPills[i].centerY() + u * 0.007f, u * 0.017f,
                    cur ? Color.rgb(20, 16, 8) : (own ? Color.WHITE : Color.argb(90, 170, 180, 195)), Paint.Align.CENTER, false);
        }
    }

    private void drawBottomHealthAndArmor(Canvas c, int w, int h, float u) {
        float bw = w * 0.26f, bh = h * 0.035f;
        float bx = (w - bw) * 0.5f, by = h * 0.935f;
        rf.set(bx - u * 0.006f, by - u * 0.006f, bx + bw + u * 0.006f, by + bh + u * 0.006f);
        ui.panel(c, rf, u * 0.008f, 0, 0.85f);
        float frac = Math.max(0f, Math.min(1f, gs.hp / (float) gs.maxHp));
        rf.set(bx, by, bx + bw, by + bh);
        ui.bar(c, rf, frac, gs.hp > 40 ? Color.rgb(245, 248, 252) : UiKit.RED, Color.argb(160, 40, 20, 20));
        ui.text(c, String.valueOf(Math.max(0, gs.hp)), rf.centerX(), rf.centerY() + u * 0.009f, u * 0.024f,
                frac > 0.5f ? Color.rgb(20, 26, 36) : Color.WHITE, Paint.Align.CENTER, false);
        // armor chips
        String vest = gs.vestLevel > 0 ? "VEST " + gs.vestLevel : "NO VEST";
        String helm = gs.helmetLevel > 0 ? "HELM " + gs.helmetLevel : "NO HELM";
        ui.text(c, vest, bx, by - u * 0.012f, u * 0.019f, gs.vestLevel > 0 ? UiKit.CYAN : UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        ui.text(c, helm, bx + bw, by - u * 0.012f, u * 0.019f, gs.helmetLevel > 0 ? UiKit.CYAN : UiKit.TEXT_DIM, Paint.Align.RIGHT, false);
        if (gs.drivingVehicle != null) {
            int kmh = Math.round(Math.abs(gs.drivingVehicle.speed) * 3.6f);
            ui.text(c, kmh + " KM/H  \u2022  CAR " + Math.round(gs.drivingVehicle.hp), w * 0.5f, by - u * 0.05f, u * 0.026f, Color.WHITE, Paint.Align.CENTER, false);
        }
        if (gs.proning) ui.text(c, "PRONE", w * 0.5f, by - u * 0.05f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
    }

    /** Plane / freefall / parachute info: altitude tape + speed + phase hint. */
    private void drawAirHud(Canvas c, int w, int h, float u) {
        BattleRoyale br = gs.br;
        if (br == null) return;
        float agl = br.playerAGL();
        float spd = (float) Math.sqrt(gs.velX * gs.velX + gs.velY * gs.velY + gs.velZ * gs.velZ) * 3.6f;
        String phase;
        if (gs.airPhase == GameState.AIR_PLANE) { phase = "IN PLANE  \u2022  JUMP WHEN READY"; spd = BattleRoyale.PLANE_SPEED * 3.6f; }
        else if (gs.airPhase == GameState.AIR_FREEFALL) phase = "FREEFALL  \u2022  PUSH FORWARD TO DIVE";
        else phase = "PARACHUTE  \u2022  STEER TO YOUR TARGET";
        rf.set(w * 0.33f, h * 0.88f, w * 0.67f, h * 0.96f);
        ui.panel(c, rf, u * 0.015f, UiKit.CYAN, 0.88f);
        ui.text(c, phase, rf.centerX(), rf.centerY() + u * 0.009f, u * 0.024f, Color.WHITE, Paint.Align.CENTER, false);
        // altitude tape on the right
        rf.set(w * 0.86f, h * 0.3f, w * 0.9f, h * 0.7f);
        ui.panel(c, rf, u * 0.008f, 0, 0.75f);
        float frac = Math.max(0f, Math.min(1f, agl / BattleRoyale.PLANE_ALT));
        float yy = rf.bottom - rf.height() * frac;
        float chuteY = rf.bottom - rf.height() * (BattleRoyale.CHUTE_AUTO_AGL / BattleRoyale.PLANE_ALT);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(160, 255, 200, 60));
        c.drawRect(rf.left, chuteY - 1.5f, rf.right, chuteY + 1.5f, p);
        p.setColor(UiKit.CYAN);
        c.drawRect(rf.left - u * 0.01f, yy - u * 0.004f, rf.right + u * 0.01f, yy + u * 0.004f, p);
        ui.text(c, Math.round(agl) + " m", rf.left - u * 0.015f, yy + u * 0.008f, u * 0.026f, Color.WHITE, Paint.Align.RIGHT, false);
        ui.text(c, Math.round(spd) + " km/h", rf.left - u * 0.012f, rf.bottom - u * 0.01f, u * 0.021f, UiKit.TEXT_DIM, Paint.Align.RIGHT, false);
        ui.text(c, "ALT", rf.centerX(), rf.top - u * 0.015f, u * 0.018f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
    }

    // ---- touch controls (custom layout)
    private void roundBg(Canvas c, float cx, float cy, float r, boolean active) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy - r * 0.3f, r * 1.2f,
                active ? Color.argb((int) (230 * layout.opacity), 255, 200, 70) : Color.argb((int) (150 * layout.opacity), 40, 50, 66),
                active ? Color.argb((int) (230 * layout.opacity), 210, 120, 20) : Color.argb((int) (150 * layout.opacity), 10, 14, 22), Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.06f);
        p.setColor(Color.argb((int) (190 * layout.opacity), 225, 235, 250));
        c.drawCircle(cx, cy, r, p);
    }

    private void bmpBtn(Canvas c, Bitmap b, float cx, float cy, float r, boolean active) {
        if (b == null) { roundBg(c, cx, cy, r, active); return; }
        if (active) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(95, 255, 205, 60));
            c.drawCircle(cx, cy, r * 1.14f, p);
        }
        bp.setAlpha((int) ((active ? 255 : 220) * layout.opacity));
        float s = active ? 1.06f : 1f;
        dst.set(cx - r * s, cy - r * s, cx + r * s, cy + r * s);
        c.drawBitmap(b, null, dst, bp);
        bp.setAlpha(255);
    }

    private void caption(Canvas c, String s, float cx, float cy, float r, float u) {
        ui.text(c, s, cx, cy + r + u * 0.024f, u * 0.017f, Color.argb((int) (230 * layout.opacity), 235, 244, 255), Paint.Align.CENTER, false);
    }

    private void badge(Canvas c, String s, float cx, float cy, float r) {
        float bx = cx + r * 0.72f, by = cy - r * 0.72f, br = r * 0.34f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(UiKit.GOLD);
        c.drawCircle(bx, by, br, p);
        ui.text(c, s, bx, by + br * 0.4f, br * 1.1f, Color.rgb(24, 18, 6), Paint.Align.CENTER, false);
    }

    private void drawControl(Canvas c, int id, float cx, float cy, float r, boolean active, float u) {
        int iconCol = Color.argb((int) (240 * layout.opacity), 240, 246, 255);
        switch (id) {
            case HudLayout.JOY:
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb((int) (70 * layout.opacity), 16, 24, 38));
                c.drawCircle(cx, cy, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u * 0.004f);
                p.setColor(Color.argb((int) (150 * layout.opacity), 225, 238, 255));
                c.drawCircle(cx, cy, r, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb((int) (215 * layout.opacity), 255, 204, 46));
                c.drawCircle(cx, cy, r * 0.4f, p);
                break;
            case HudLayout.FIRE_R:
            case HudLayout.FIRE_L: bmpBtn(c, icFire, cx, cy, r, active); break;
            case HudLayout.SCOPE: bmpBtn(c, icScope, cx, cy, r, active);
                caption(c, gs.currentWeapon == GameState.W_AWM ? "8x" : (gs.currentWeapon == GameState.W_SCAR ? "2x" : "ADS"), cx, cy, r, u); break;
            case HudLayout.JUMP: bmpBtn(c, icJump, cx, cy, r, active); caption(c, "JUMP", cx, cy, r, u); break;
            case HudLayout.CROUCH: bmpBtn(c, icCrouch, cx, cy, r, active); caption(c, "CROUCH", cx, cy, r, u); break;
            case HudLayout.PRONE: roundBg(c, cx, cy, r, active); ui.iconProne(c, cx, cy, r * 1.1f, active ? Color.rgb(30, 20, 6) : iconCol); caption(c, "PRONE", cx, cy, r, u); break;
            case HudLayout.RUN: bmpBtn(c, icSprint, cx, cy, r, active); caption(c, "SPRINT", cx, cy, r, u); break;
            case HudLayout.SHIELD: roundBg(c, cx, cy, r, active); ui.iconShield(c, cx, cy, r * 1.05f, active ? Color.rgb(30, 20, 6) : Color.rgb(205, 180, 140));
                caption(c, "SHIELD", cx, cy, r, u); badge(c, String.valueOf(gs.glooCount), cx, cy, r); break;
            case HudLayout.HEAL: bmpBtn(c, icMedkit, cx, cy, r, active); badge(c, String.valueOf(gs.medkitCount), cx, cy, r); break;
            case HudLayout.RELOAD: roundBg(c, cx, cy, r, active); ui.iconReload(c, cx, cy, r * 1.1f, iconCol); break;
        }
    }

    private void drawTouchControls(Canvas c, int w, int h, float u) {
        for (int i = 0; i < HudLayout.COUNT; i++) rCtl[i].setEmpty();
        rDriveBtn.setEmpty(); rCrateBtn.setEmpty(); rAirBtn.setEmpty();
        // joystick (floating, BGMI-style follow)
        float jr = layout.r[HudLayout.JOY] * u;
        joyRadius = jr;
        float defX = layout.x[HudLayout.JOY] * w, defY = layout.y[HudLayout.JOY] * h;
        float jcx = movePtr != -1 ? joyCenterX : defX, jcy = movePtr != -1 ? joyCenterY : defY;
        float kx = movePtr != -1 ? joyKnobX : defX, ky = movePtr != -1 ? joyKnobY : defY;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (70 * layout.opacity), 16, 24, 38));
        c.drawCircle(jcx, jcy, jr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u * 0.004f);
        p.setColor(Color.argb((int) (150 * layout.opacity), 225, 238, 255));
        c.drawCircle(jcx, jcy, jr, p);
        // direction arc
        if (movePtr != -1 && (kx != jcx || ky != jcy)) {
            float ang = (float) Math.toDegrees(Math.atan2(ky - jcy, kx - jcx));
            p.setStrokeWidth(u * 0.008f);
            p.setColor(Color.argb(200, 255, 204, 46));
            rf.set(jcx - jr, jcy - jr, jcx + jr, jcy + jr);
            c.drawArc(rf, ang - 30f, 60f, false, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (220 * layout.opacity), 255, 204, 46));
        c.drawCircle(kx, ky, jr * 0.4f, p);
        // sprint-lock target above the stick
        if (movePtr != -1 && gs.airPhase == GameState.AIR_NONE) {
            float sy = jcy - jr * 1.75f;
            roundBg(c, jcx, sy, jr * 0.3f, sprintZone || gs.sprintLocked);
            if (icSprint != null) { dst.set(jcx - jr * 0.24f, sy - jr * 0.24f, jcx + jr * 0.24f, sy + jr * 0.24f); c.drawBitmap(icSprint, null, dst, bp); }
        } else if (gs.sprintLocked) {
            ui.text(c, "SPRINT LOCKED", defX, defY - jr * 1.3f, u * 0.02f, UiKit.GOLD, Paint.Align.CENTER, false);
        }

        // ---- air phases: one big context button
        if (gs.airPhase != GameState.AIR_NONE) {
            if (gs.airPhase == GameState.AIR_CHUTE) return;
            float r = u * 0.085f;
            float cx = layout.x[HudLayout.FIRE_R] * w, cy = layout.y[HudLayout.FIRE_R] * h;
            rAirBtn.set(cx - r, cy - r, cx + r, cy + r);
            roundBg(c, cx, cy, r, true);
            if (gs.airPhase == GameState.AIR_PLANE) {
                bmpBtn(c, icJump, cx, cy, r * 0.8f, false);
                ui.text(c, "JUMP", cx, cy + r + u * 0.035f, u * 0.03f, UiKit.GOLD, Paint.Align.CENTER, false);
            } else {
                ui.iconChute(c, cx, cy, r * 1.2f, Color.rgb(30, 20, 6));
                ui.text(c, "PARACHUTE", cx, cy + r + u * 0.035f, u * 0.028f, UiKit.GOLD, Paint.Align.CENTER, false);
            }
            return;
        }

        // ---- contextual DRIVE / OPEN CRATE
        float ctxY = h * 0.6f;
        if (gs.drivingVehicle != null || gs.nearbyVehicle != null) {
            rDriveBtn.set(w * 0.43f, ctxY, w * 0.57f, ctxY + h * 0.1f);
            boolean driving = gs.drivingVehicle != null;
            ui.darkButton(c, rDriveBtn, driving ? "EXIT" : "DRIVE", driving ? UiKit.RED : Color.rgb(60, 230, 130), pressed(rDriveBtn), true);
            ctxY -= h * 0.12f;
        }
        if (gs.br != null && gs.br.nearestClosedDrop(gs.posX, gs.posZ, 2.6f) != null) {
            rCrateBtn.set(w * 0.41f, ctxY, w * 0.59f, ctxY + h * 0.1f);
            ui.goldButton(c, rCrateBtn, "OPEN CRATE", null, gs.clock, pressed(rCrateBtn));
        }
        if (gs.drivingVehicle != null) {
            // driving: fire = boost, keep only RIGHT FIRE
            float cx = layout.x[HudLayout.FIRE_R] * w, cy = layout.y[HudLayout.FIRE_R] * h, r = layout.r[HudLayout.FIRE_R] * u;
            drawControl(c, HudLayout.FIRE_R, cx, cy, r, rightFirePtr != -1, u);
            rCtl[HudLayout.FIRE_R].set(cx - r, cy - r, cx + r, cy + r);
            return;
        }
        for (int i = 1; i < HudLayout.COUNT; i++) {
            float cx = layout.x[i] * w, cy = layout.y[i] * h, r = layout.r[i] * u;
            boolean active = false;
            switch (i) {
                case HudLayout.FIRE_R: active = rightFirePtr != -1; break;
                case HudLayout.FIRE_L: active = leftFirePtr != -1; break;
                case HudLayout.SCOPE: active = gs.scoped; break;
                case HudLayout.JUMP: active = !gs.onGround; break;
                case HudLayout.CROUCH: active = gs.crouching; break;
                case HudLayout.PRONE: active = gs.proning; break;
                case HudLayout.RUN: active = gs.sprintLocked; break;
                case HudLayout.HEAL: active = gs.healCd > 0f; break;
                case HudLayout.RELOAD: active = gs.reloading; break;
            }
            drawControl(c, i, cx, cy, r, active, u);
            rCtl[i].set(cx - r, cy - r, cx + r, cy + r);
        }
    }

    // ---- full map overlay
    private void drawFullMap(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        c.drawColor(Color.argb(215, 4, 6, 10));
        float S = mapScaleWorld();
        float side = h * 0.9f;
        rf.set(w * 0.5f - side * 0.5f, h * 0.05f, w * 0.5f + side * 0.5f, h * 0.95f);
        if (miniMap != null && gs.map.terrain != null) c.drawBitmap(miniMap, null, rf, bp);
        else { p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(40, 60, 40)); c.drawRect(rf, p); }
        float sc = side / S;
        float ox = rf.left, oy = rf.top;
        // grid
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(Color.argb(60, 255, 255, 255));
        for (int i = 1; i < 8; i++) {
            c.drawLine(rf.left + side * i / 8f, rf.top, rf.left + side * i / 8f, rf.bottom, p);
            c.drawLine(rf.left, rf.top + side * i / 8f, rf.right, rf.top + side * i / 8f, p);
        }
        if (gs.map.big != null) {
            for (int i = 0; i < gs.map.big.pois.size(); i++) {
                BigMap.Poi poi = gs.map.big.pois.get(i);
                if (poi.name == null) continue;
                ui.text(c, poi.name.toUpperCase(), ox + poi.x * sc, oy + poi.z * sc, u * 0.018f, Color.WHITE, Paint.Align.CENTER, false);
            }
        }
        drawZoneCircles(c, ox, oy, sc, u);
        if (gs.br != null) {
            BattleRoyale br = gs.br;
            if (br.planeActive) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u * 0.004f);
                p.setColor(Color.argb(220, 255, 255, 255));
                c.drawLine(ox + br.planeAx * sc, oy + br.planeAz * sc, ox + br.planeBx * sc, oy + br.planeBz * sc, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox + br.planeX * sc, oy + br.planeZ * sc, u * 0.008f, p);
            }
            for (int i = 0; i < br.drops.size(); i++) {
                BattleRoyale.Airdrop d = br.drops.get(i);
                ui.iconCrate(c, ox + d.x * sc, oy + d.z * sc, u * 0.03f, d.opened ? UiKit.TEXT_DIM : UiKit.RED);
            }
        }
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (e.alive && e.friendly) { p.setStyle(Paint.Style.FILL); p.setColor(UiKit.CYAN); c.drawCircle(ox + e.x * sc, oy + e.z * sc, u * 0.008f, p); }
        }
        drawPlayerArrow(c, ox + gs.posX * sc, oy + gs.posZ * sc, u * 0.02f, gs.yaw);
        ui.text(c, "TAP ANYWHERE TO CLOSE", w * 0.5f, h * 0.99f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        if (gs.map.big != null) {
            int gx = Math.round(gs.posX), gz = Math.round(gs.posZ);
            ui.text(c, "GRID " + gx + " / " + gz, rf.left - u * 0.02f, rf.top + u * 0.03f, u * 0.02f, UiKit.TEXT, Paint.Align.RIGHT, false);
        }
    }

    // ================================================================ PAUSE + END SCREENS
    private void drawPauseModal(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        c.drawColor(Color.argb(180, 4, 6, 10));
        rf.set(w * 0.3f, h * 0.12f, w * 0.7f, h * 0.88f);
        ui.panel(c, rf, u * 0.03f, UiKit.GOLD, 0.97f);
        ui.spaced(c, "PAUSED", w * 0.5f, h * 0.24f, u * 0.05f, u * 0.012f, UiKit.GOLD);
        rResume.set(w * 0.35f, h * 0.31f, w * 0.65f, h * 0.43f);
        ui.goldButton(c, rResume, "RESUME", null, gs.clock, pressed(rResume));
        rPauseSettings.set(w * 0.35f, h * 0.46f, w * 0.65f, h * 0.56f);
        ui.darkButton(c, rPauseSettings, "SETTINGS", UiKit.CYAN, pressed(rPauseSettings), false);
        rRestart.set(w * 0.35f, h * 0.59f, w * 0.65f, h * 0.69f);
        ui.darkButton(c, rRestart, gs.lanMatch ? "(LAN) RESTART N/A" : "RESTART MATCH", UiKit.GOLD, pressed(rRestart), false);
        rQuitLobby.set(w * 0.35f, h * 0.72f, w * 0.65f, h * 0.82f);
        ui.darkButton(c, rQuitLobby, "EXIT TO LOBBY", UiKit.RED, pressed(rQuitLobby), false);
    }

    private void drawEndScreen(Canvas c, int w, int h, boolean win) {
        float u = Math.min(w, h), t = gs.clock;
        // background: blurred-ish dark + god rays (win) or desaturated red (oops)
        c.drawColor(win ? Color.argb(255, 14, 10, 4) : Color.argb(255, 12, 8, 10));
        Bitmap bg = win ? loadBg[0] : loadBg[1];
        drawBitmapCover(c, bg, 0, 0, w, h, 1.1f, (float) Math.sin(t * 0.05f) * 0.5f, 0f, win ? 90 : 60);
        if (win) {
            c.save();
            c.rotate((t * 12f) % 360f, w * 0.5f, h * 0.32f);
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 12; i++) {
                path.reset();
                path.moveTo(w * 0.5f, h * 0.32f);
                double a0 = i * Math.PI / 6, a1 = a0 + 0.16;
                float L = Math.max(w, h);
                path.lineTo(w * 0.5f + (float) Math.cos(a0) * L, h * 0.32f + (float) Math.sin(a0) * L);
                path.lineTo(w * 0.5f + (float) Math.cos(a1) * L, h * 0.32f + (float) Math.sin(a1) * L);
                path.close();
                p.setColor(Color.argb(28, 255, 200, 80));
                c.drawPath(path, p);
            }
            c.restore();
        }
        vignette(c, w, h, 220);
        float appear = Math.min(1f, endT() * 2.2f);
        float pop = 1f + 0.35f * (float) Math.max(0f, 1f - appear * 1.4f);
        String title = win ? "BRAVO WIN!" : "OOPS!";
        int tc = win ? UiKit.GOLD : UiKit.RED;
        c.save();
        c.scale(pop, pop, w * 0.5f, h * 0.27f);
        // title with metallic gradient
        tp.setTextSize(u * 0.15f);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setColor(Color.argb((int) (180 * appear), 0, 0, 0));
        c.drawText(title, w * 0.5f + u * 0.008f, h * 0.31f + u * 0.01f, tp);
        tp.setShader(new LinearGradient(0, h * 0.17f, 0, h * 0.32f,
                win ? new int[]{Color.rgb(255, 250, 200), Color.rgb(255, 196, 40), Color.rgb(200, 100, 10)}
                    : new int[]{Color.rgb(255, 200, 200), Color.rgb(255, 70, 60), Color.rgb(140, 20, 20)}, null, Shader.TileMode.CLAMP));
        tp.setAlpha((int) (255 * appear));
        c.drawText(title, w * 0.5f, h * 0.31f, tp);
        tp.setShader(null);
        tp.setAlpha(255);
        c.restore();
        String sub;
        if (win) sub = gs.lanMatch ? "YOUR TEAM DOMINATED THE LOBBY" : "WINNER WINNER  \u2022  #1 OF " + (gs.gameMode == Level.MODE_CLASSIC_BR ? BattleRoyale.TOTAL_PLAYERS : 1);
        else if (gs.gameMode == Level.MODE_CLASSIC_BR) sub = "#" + Math.max(2, gs.finalRank) + "  \u2022  ELIMINATED BY " + (gs.deathCause.length() > 0 ? gs.deathCause : "ENEMY");
        else sub = gs.deathCause.length() > 0 ? "ELIMINATED BY " + gs.deathCause : "BETTER LUCK NEXT TIME";
        ui.text(c, sub, w * 0.5f, h * 0.4f, u * 0.032f, win ? Color.WHITE : Color.rgb(255, 200, 200), Paint.Align.CENTER, false);

        // stats row
        String[] lab = {"KILLS", "HEADSHOTS", "DAMAGE", "SURVIVED", "SCORE"};
        String[] val = {String.valueOf(gs.kills), String.valueOf(gs.headshots), String.valueOf(gs.damageDealt), fmtTime(gs.matchTime), String.valueOf(gs.score)};
        float cw = w * 0.15f, gap = w * 0.012f;
        float x0 = w * 0.5f - (cw * 5 + gap * 4) * 0.5f;
        for (int i = 0; i < 5; i++) {
            float k = Math.max(0f, Math.min(1f, endT() * 3f - 0.6f - i * 0.15f));
            rf.set(x0 + i * (cw + gap), h * 0.47f + (1f - k) * h * 0.05f, x0 + i * (cw + gap) + cw, h * 0.64f + (1f - k) * h * 0.05f);
            ui.panel(c, rf, u * 0.018f, tc, 0.9f * k);
            ui.text(c, val[i], rf.centerX(), rf.top + rf.height() * 0.55f, u * 0.045f, Color.argb((int) (255 * k), 255, 255, 255), Paint.Align.CENTER, false);
            ui.text(c, lab[i], rf.centerX(), rf.top + rf.height() * 0.85f, u * 0.018f, Color.argb((int) (220 * k), 160, 175, 195), Paint.Align.CENTER, false);
        }
        if (gs.score >= gs.highScore && gs.score > 0) ui.text(c, "NEW BEST SCORE!", w * 0.5f, h * 0.7f, u * 0.026f, UiKit.GOLD, Paint.Align.CENTER, false);
        rRestart.set(w * 0.27f, h * 0.76f, w * 0.49f, h * 0.9f);
        rQuitLobby.set(w * 0.51f, h * 0.76f, w * 0.73f, h * 0.9f);
        if (gs.lanMatch) {
            rRestart.setEmpty();
            rQuitLobby.set(w * 0.39f, h * 0.76f, w * 0.61f, h * 0.9f);
            ui.goldButton(c, rQuitLobby, "LOBBY", null, t, pressed(rQuitLobby));
        } else {
            ui.goldButton(c, rRestart, "PLAY AGAIN", null, t, pressed(rRestart));
            ui.darkButton(c, rQuitLobby, "LOBBY", UiKit.TEXT, pressed(rQuitLobby), false);
        }
    }

    private void fillRound(Canvas c, RectF r, float rad, int fillCol, int strokeCol, float strokeW) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fillCol);
        c.drawRoundRect(r, rad, rad, p);
        if (strokeW > 0f) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(strokeW);
            p.setColor(strokeCol);
            c.drawRoundRect(r, rad, rad, p);
        }
    }

    // ================================================================ TOUCH
    private int lastScreenSeen = -1;
    private float endStart = 0f;

    private float endT() {
        if (lastScreenSeen != gs.screen) {
            lastScreenSeen = gs.screen;
            endStart = gs.clock;
        }
        return gs.clock - endStart;
    }

    private void click() { if (gs.sound != null) gs.sound.uiClick(); }
    private void confirm() { if (gs.sound != null) gs.sound.uiConfirm(); }
    private void back() { if (gs.sound != null) gs.sound.uiBack(); }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int idx = ev.getActionIndex();
        int pid = ev.getPointerId(idx);
        float x = ev.getX(idx), y = ev.getY(idx);
        boolean down = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN;
        boolean up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL;

        synchronized (gs) {
            int sc = gs.screen;
            if (sc != GameState.SCREEN_PLAYING) {
                boolean r = menuTouch(ev, action, x, y, down, up);
                invalidate();
                return r;
            }
            playTouch(ev, action, idx, pid, x, y);
        }
        invalidate();
        return true;
    }

    /** Menus fire on release (with pressed-state feedback), sliders/drags track on move. */
    private boolean menuTouch(MotionEvent ev, int action, float x, float y, boolean down, boolean up) {
        int sc = gs.screen;
        int w = getWidth(), h = getHeight();
        if (sc == GameState.SCREEN_SPLASH) {
            if (up && gs.splashTimer > 0.8f) { gs.splashTimer = 99f; }
            return true;
        }
        if (sc == GameState.SCREEN_LOADING) return true;

        RectF[] candidates = currentButtons();
        if (down) {
            downRect = null;
            for (RectF r : candidates) if (r != null && !r.isEmpty() && r.contains(x, y)) { downRect = r; break; }
            // drags
            if (sc == GameState.SCREEN_LOBBY && !modePicker && downRect == null && x > w * 0.3f && x < w * 0.68f) {
                lobbyDragPtr = ev.getPointerId(ev.getActionIndex());
                lobbyDragX = x;
            }
            if (sc == GameState.SCREEN_SETTINGS && !hudEdit) {
                if (hitSlider(rSl1, x, y)) sliderDrag = 1; else if (hitSlider(rSl2, x, y)) sliderDrag = 2;
                if (sliderDrag > 0) { applySlider(x); downRect = null; }
            }
            if (sc == GameState.SCREEN_SETTINGS && hudEdit) {
                if (hitSlider(rEdSize, x, y)) { sliderDrag = 3; applySlider(x); downRect = null; }
                else if (hitSlider(rEdOpacity, x, y)) { sliderDrag = 4; applySlider(x); downRect = null; }
                else if (downRect == null) {
                    for (int i = HudLayout.COUNT - 1; i >= 0; i--) {
                        if (rCtl[i].contains(x, y)) {
                            editSel = i; editDrag = i;
                            editOffX = x - layout.x[i] * w; editOffY = y - layout.y[i] * h;
                            click();
                            break;
                        }
                    }
                }
            }
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (lobbyDragPtr != -1) {
                int pi = ev.findPointerIndex(lobbyDragPtr);
                if (pi >= 0) { float mx = ev.getX(pi); gs.lobbySpin += (mx - lobbyDragX) * 0.012f; lobbyDragX = mx; }
            }
            if (sliderDrag > 0) applySlider(ev.getX(0));
            if (editDrag >= 0) {
                layout.x[editDrag] = clamp01((ev.getX(0) - editOffX) / w);
                layout.y[editDrag] = clamp01((ev.getY(0) - editOffY) / h);
            }
            if (downRect != null && !downRect.contains(ev.getX(0), ev.getY(0))) downRect = null;
            return true;
        }
        if (!up) return true;
        lobbyDragPtr = -1;
        if (sliderDrag > 0) { sliderDrag = -1; gs.saveSettings(); return true; }
        if (editDrag >= 0) { editDrag = -1; return true; }
        RectF hit = downRect;
        downRect = null;
        if (hit == null || !hit.contains(x, y)) return true;
        onMenuButton(hit);
        return true;
    }

    private boolean hitSlider(RectF r, float x, float y) {
        return !r.isEmpty() && x > r.left - 30 && x < r.right + 30 && Math.abs(y - r.centerY()) < Math.max(40f, getHeight() * 0.06f);
    }

    private void applySlider(float x) {
        RectF r = sliderDrag == 1 ? rSl1 : sliderDrag == 2 ? rSl2 : sliderDrag == 3 ? rEdSize : rEdOpacity;
        float f = clamp01((x - r.left) / r.width());
        if (sliderDrag == 3) { layout.r[editSel] = 0.03f + f * 0.14f; return; }
        if (sliderDrag == 4) { layout.opacity = 0.3f + f * 0.7f; return; }
        if (settingsTab == 0) {
            float v = SENS_MIN + f * (SENS_MAX - SENS_MIN);
            if (sliderDrag == 1) gs.sensCam = v; else gs.sensAds = v;
        } else if (settingsTab == 2) {
            if (sliderDrag == 1) gs.musicVol = f; else gs.sfxVol = f;
            if (gs.sound != null) gs.sound.setVolumes(gs.musicVol, gs.sfxVol);
        }
    }

    private RectF[] currentButtons() {
        switch (gs.screen) {
            case GameState.SCREEN_LOBBY:
                if (modePicker) return new RectF[]{rBack, rModeOpts[0], rModeOpts[1], rModeOpts[2], rModeOpts[3]};
                return new RectF[]{rStart, rModeCard, rSettings, rSound, rHowTo, rLanTile, rTrainTile, rHudTile, rSetTile,
                        rWeaponChips[0], rWeaponChips[1], rWeaponChips[2], rWeaponChips[3], rWeaponChips[4], rPlayerCard};
            case GameState.SCREEN_HOWTO: return new RectF[]{rBack};
            case GameState.SCREEN_SETTINGS:
                if (hudEdit) return new RectF[]{rEdReset, rEdSave};
                return new RectF[]{rBack, rTabs[0], rTabs[1], rTabs[2], rTabs[3], rName, rFps, rOpenEditor, rGfx[0], rGfx[1], rGfx[2]};
            case GameState.SCREEN_LAN:
                return new RectF[]{rBack, rHostTdm, rHostBr, rLanStart, rLanLeave, rHostRows[0], rHostRows[1], rHostRows[2], rHostRows[3], rHostRows[4], rHostRows[5]};
            case GameState.SCREEN_PAUSED: return new RectF[]{rResume, rPauseSettings, rRestart, rQuitLobby};
            case GameState.SCREEN_GAMEOVER:
            case GameState.SCREEN_VICTORY: return new RectF[]{rRestart, rQuitLobby};
        }
        return new RectF[0];
    }

    private void onMenuButton(RectF b) {
        int sc = gs.screen;
        if (sc == GameState.SCREEN_LOBBY) {
            if (modePicker) {
                if (b == rBack) { modePicker = false; back(); return; }
                for (int i = 0; i < 4; i++) if (b == rModeOpts[i]) { gs.selectMode(i); modePicker = false; confirm(); return; }
                return;
            }
            if (b == rStart) { confirm(); resetPointers(); gs.requestStart(); return; }
            if (b == rModeCard) { modePicker = true; if (gs.sound != null) gs.sound.uiOpen(); return; }
            if (b == rSettings || b == rSetTile) { openSettings(0, GameState.SCREEN_LOBBY); return; }
            if (b == rHudTile) { openSettings(3, GameState.SCREEN_LOBBY); hudEdit = true; return; }
            if (b == rSound) { gs.sound.setEnabled(!gs.sound.isEnabled()); click(); return; }
            if (b == rHowTo) { gs.screen = GameState.SCREEN_HOWTO; click(); return; }
            if (b == rTrainTile) { gs.selectMode(Level.MODE_TRAINING); confirm(); resetPointers(); gs.requestStart(); return; }
            if (b == rLanTile) { gs.screen = GameState.SCREEN_LAN; gs.lan.browse(); if (gs.sound != null) gs.sound.uiOpen(); return; }
            if (b == rPlayerCard) { randomName(); return; }
            for (int i = 0; i < 5; i++) if (b == rWeaponChips[i]) { gs.lobbyWeapon = i; if (gs.sound != null) gs.sound.uiSwitch(); return; }
            return;
        }
        if (sc == GameState.SCREEN_HOWTO) { if (b == rBack) { gs.screen = GameState.SCREEN_LOBBY; back(); } return; }
        if (sc == GameState.SCREEN_SETTINGS) {
            if (hudEdit) {
                if (b == rEdReset) { layout.reset(); back(); }
                else if (b == rEdSave) { layout.save(gs.prefs()); hudEdit = false; confirm(); }
                return;
            }
            if (b == rBack) { gs.saveSettings(); gs.screen = settingsReturn; back(); return; }
            for (int i = 0; i < 4; i++) if (b == rTabs[i]) { settingsTab = i; if (gs.sound != null) gs.sound.uiSwitch(); return; }
            if (b == rName) { randomName(); return; }
            if (b == rFps) { gs.showFps = !gs.showFps; gs.saveSettings(); click(); return; }
            if (b == rOpenEditor) { hudEdit = true; if (gs.sound != null) gs.sound.uiOpen(); return; }
            for (int i = 0; i < 3; i++) if (b == rGfx[i]) { gs.graphicsQuality = i; gs.saveSettings(); click(); return; }
            return;
        }
        if (sc == GameState.SCREEN_LAN) {
            LanSession lan = gs.lan;
            if (b == rBack || b == rLanLeave) { lan.close(); if (b == rLanLeave) lan.browse(); else gs.screen = GameState.SCREEN_LOBBY; back(); return; }
            if (b == rHostTdm) { lan.host(Level.MODE_CLASH_TDM); confirm(); return; }
            if (b == rHostBr) { lan.host(Level.MODE_CLASSIC_BR); confirm(); return; }
            if (b == rLanStart) { confirm(); resetPointers(); lan.hostStart(); return; }
            for (int i = 0; i < 6; i++) if (b == rHostRows[i] && i < lan.hosts.size()) { lan.join(lan.hosts.get(i)); click(); return; }
            return;
        }
        if (sc == GameState.SCREEN_PAUSED) {
            if (b == rResume) { gs.screen = GameState.SCREEN_PLAYING; click(); }
            else if (b == rPauseSettings) { openSettings(0, GameState.SCREEN_PAUSED); }
            else if (b == rRestart && !gs.lanMatch) { resetPointers(); confirm(); gs.screen = GameState.SCREEN_LOBBY; gs.requestStart(); }
            else if (b == rQuitLobby) { resetPointers(); back(); gs.goToLobby(); }
            return;
        }
        if (sc == GameState.SCREEN_GAMEOVER || sc == GameState.SCREEN_VICTORY) {
            if (b == rRestart && !gs.lanMatch) { resetPointers(); confirm(); gs.screen = GameState.SCREEN_LOBBY; gs.requestStart(); }
            else if (b == rQuitLobby) { resetPointers(); back(); gs.goToLobby(); }
        }
    }

    private void openSettings(int tab, int ret) {
        settingsTab = tab;
        settingsReturn = ret;
        hudEdit = false;
        gs.screen = GameState.SCREEN_SETTINGS;
        if (gs.sound != null) gs.sound.uiOpen();
    }

    private static final String[] NAME_A = {"Shadow", "Viper", "Ghost", "Blaze", "Raptor", "Nova", "Titan", "Cobra", "Storm", "Rogue", "Falcon", "Hunter"};

    private void randomName() {
        gs.playerName = NAME_A[(int) (Math.random() * NAME_A.length)] + "_" + (10 + (int) (Math.random() * 989));
        gs.lan.myName = gs.playerName;
        gs.saveSettings();
        click();
    }

    // ---- gameplay multi-touch
    private void playTouch(MotionEvent ev, int action, int idx, int pid, float x, float y) {
        int w = getWidth(), h = getHeight();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (mapOpen) { mapOpen = false; click(); return; }
                if (rPause.contains(x, y)) { resetPointers(); gs.screen = GameState.SCREEN_PAUSED; click(); return; }
                if (rMinimap.contains(x, y)) { mapOpen = true; if (gs.sound != null) gs.sound.uiOpen(); return; }
                if (rCamMode.contains(x, y)) { gs.toggleCameraMode(); return; }
                if (!rAirBtn.isEmpty() && rAirBtn.contains(x, y)) { gs.jump(); return; }
                if (!rDriveBtn.isEmpty() && rDriveBtn.contains(x, y)) { gs.toggleDrive(); return; }
                if (!rCrateBtn.isEmpty() && rCrateBtn.contains(x, y)) { if (gs.tryOpenCrate() && gs.sound != null) gs.sound.playCrateOpen(); return; }
                if (!rWeaponCard.isEmpty() && rWeaponCard.contains(x, y)) { gs.cycleNextWeapon(); return; }
                for (int s = 0; s < 5; s++) if (!rSlotPills[s].isEmpty() && rSlotPills[s].contains(x, y)) { gs.selectWeapon(s); return; }

                if (gs.airPhase == GameState.AIR_NONE) {
                    if (gs.drivingVehicle == null) {
                        if (hit(HudLayout.RUN, x, y)) { gs.toggleSprintLock(); return; }
                        if (hit(HudLayout.SCOPE, x, y)) { gs.toggleScope(); return; }
                        if (hit(HudLayout.JUMP, x, y)) { gs.jump(); return; }
                        if (hit(HudLayout.CROUCH, x, y)) { gs.toggleCrouch(); return; }
                        if (hit(HudLayout.PRONE, x, y)) { gs.toggleProne(); return; }
                        if (hit(HudLayout.SHIELD, x, y)) { gs.deployGlooWall(); return; }
                        if (hit(HudLayout.HEAL, x, y)) { gs.useMedkit(); return; }
                        if (hit(HudLayout.RELOAD, x, y)) { gs.reload(); return; }
                        if (hit(HudLayout.FIRE_L, x, y) && leftFirePtr == -1) { leftFirePtr = pid; gs.fireHeld = true; return; }
                    }
                    if (hit(HudLayout.FIRE_R, x, y) && rightFirePtr == -1) {
                        rightFirePtr = pid; lastFireX = x; lastFireY = y; gs.fireHeld = true; return;
                    }
                }
                // floating joystick zone: left 45% / lower 60%
                if (x < w * 0.45f && y > h * 0.38f && movePtr == -1) {
                    movePtr = pid;
                    joyCenterX = x; joyCenterY = y; joyKnobX = x; joyKnobY = y;
                    gs.moveJoyX = 0f; gs.moveJoyY = 0f;
                    sprintZone = false;
                    return;
                }
                if (lookPtr == -1) { lookPtr = pid; lastLookX = x; lastLookY = y; }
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
                        // sprint lock zone: drag straight up well beyond the ring
                        float szx = joyCenterX, szy = joyCenterY - maxR * 1.75f;
                        sprintZone = gs.airPhase == GameState.AIR_NONE && (mx - szx) * (mx - szx) + (my - szy) * (my - szy) < (maxR * 0.55f) * (maxR * 0.55f);
                        if (dist > maxR && !sprintZone && dist > maxR * 1.35f && dy > -maxR * 1.2f) {
                            // BGMI floating stick: the base follows the thumb when it slides past the ring
                            float over = dist - maxR * 1.35f;
                            joyCenterX += dx / dist * over;
                            joyCenterY += dy / dist * over;
                            dx = mx - joyCenterX; dy = my - joyCenterY;
                            dist = (float) Math.sqrt(dx * dx + dy * dy);
                        }
                        if (dist > maxR) { dx = dx / dist * maxR; dy = dy / dist * maxR; }
                        joyKnobX = joyCenterX + dx;
                        joyKnobY = joyCenterY + dy;
                        float jx = dx / maxR, jy = -dy / maxR;
                        float mag = (float) Math.sqrt(jx * jx + jy * jy);
                        if (mag < 0.08f) { jx = 0f; jy = 0f; }       // deadzone
                        gs.moveJoyX = jx; gs.moveJoyY = jy;
                    } else if (id == rightFirePtr) {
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
                if (action == MotionEvent.ACTION_CANCEL) { resetPointers(); break; }
                if (pid == movePtr) {
                    if (sprintZone && !gs.sprintLocked) gs.toggleSprintLock();
                    sprintZone = false;
                    movePtr = -1;
                    gs.moveJoyX = 0f; gs.moveJoyY = 0f;
                }
                if (pid == lookPtr) lookPtr = -1;
                if (pid == rightFirePtr) rightFirePtr = -1;
                if (pid == leftFirePtr) leftFirePtr = -1;
                gs.fireHeld = rightFirePtr != -1 || leftFirePtr != -1;
                break;
            }
        }
    }

    private boolean hit(int id, float x, float y) {
        RectF r = rCtl[id];
        if (r.isEmpty()) return false;
        float cx = r.centerX(), cy = r.centerY(), rad = r.width() * 0.5f * 1.15f;   // generous hit area
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= rad * rad;
    }

    private void resetPointers() {
        movePtr = -1;
        lookPtr = -1;
        rightFirePtr = -1;
        leftFirePtr = -1;
        sprintZone = false;
        gs.moveJoyX = 0f;
        gs.moveJoyY = 0f;
        gs.fireHeld = false;
        mapOpen = false;
    }
}
