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
    /** v7: UI thread announces it wants the gs lock so the GL thread yields (prevents input ANRs on slow GPUs). */
    public static final java.util.concurrent.atomic.AtomicInteger uiWaiting = new java.util.concurrent.atomic.AtomicInteger();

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
            rDriveBtn = new RectF(), rCrateBtn = new RectF(), rAirBtn = new RectF(), rZipBtn = new RectF();
    // v7: stash / shop context buttons, grenade swap pill, shop modal
    // v7 Gold Royale (lobby lucky draw)
    private final RectF rGoldCard = new RectF(), rRoyaleSpin = new RectF(), rRoyaleBack = new RectF();
    private final RectF[] rSkinBtn = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private boolean royaleOpen = false;
    // v10 heroes screen
    private boolean heroOpen = false;
    private final RectF rHeroCard = new RectF(), rHeroBack = new RectF(), rHeroAction = new RectF();
    private final RectF[] rHeroTiles = new RectF[Heroes.COUNT];
    private final Bitmap[] heroPortrait = new Bitmap[Heroes.COUNT];
    private String heroMsg = null; private float heroMsgT = 0f;
    private final RectF[] rTone = newRects(GameState.SKIN_TONES.length);   // v11 complexion swatches
    private int royaleTarget = -1;
    private long royaleStartNs = 0L;
    private float royaleShownResult = 0f;
    private static final float ROYALE_SPIN_S = 3.4f;
    private final RectF rStashBtn = new RectF(), rShopBtn = new RectF(), rNadeSwap = new RectF(), rShopClose = new RectF();
    private final RectF rEatBtn = new RectF();   // v8 food stall
    static final int[] BUFF_COL = {0xFFFFFFFF, 0xFF38E1FF, 0xFFFFC23A, 0xFF5CFF7A, 0xFFC08CFF};
    static final String[] BUFF_TAG = {"", "SPD", "SHD", "HP+", "JMP"};
    private final RectF[] rShopItem = new RectF[GameState.SHOP_NAMES.length];
    { for (int i = 0; i < rShopItem.length; i++) rShopItem[i] = new RectF(); }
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
        loadGemIcons(am);
        for (int i = 0; i < Heroes.COUNT; i++) { rHeroTiles[i] = new RectF(); heroPortrait[i] = GxAssets.loadBitmap(am, "ui/hero_" + Heroes.ID[i] + ".jpg"); }
        miniMap = loadScaled(am, "map/bharat_mini.jpg", 1);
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
        int sc = c.getSaveCount();
        try {
            drawImpl(c);
        } catch (RuntimeException ex) {
            CrashGuard.recovered("hud", ex);
        } finally {
            if (c.getSaveCount() > sc) c.restoreToCount(sc);
            p.setShader(null); p.setAlpha(255); p.setStyle(Paint.Style.FILL);
        }
    }

    private void drawImpl(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = System.nanoTime();
        if (lastFrameNs != 0) {
            float dt = (now - lastFrameNs) / 1e9f;
            if (dt > 0f && dt < 1f) fps += (1f / dt - fps) * 0.05f;
        }
        lastFrameNs = now;

        uiWaiting.incrementAndGet();
        synchronized (gs) {
            uiWaiting.decrementAndGet();
            switch (gs.screen) {
                case GameState.SCREEN_SPLASH: drawSplash(c, w, h); break;
                case GameState.SCREEN_LOADING: drawLoading(c, w, h); break;
                case GameState.SCREEN_LOBBY:
                    if (heroOpen) { drawHeroes(c, w, h); break; }
                    if (storeOpen) { drawStore(c, w, h); if (royaleOpen) drawGoldRoyale(c, w, h); break; }
                    drawLobby(c, w, h);
                    if (CrashGuard.lastCrash != null && !modePicker && !royaleOpen && !storeOpen) {
                        float uu = Math.min(w, h);
                        String msg = CrashGuard.lastCrash;
                        if (msg.length() > 110) msg = msg.substring(0, 110) + "\u2026";
                        p.setColor(Color.argb(170, 60, 0, 0));
                        c.drawRect(0, h - uu * 0.05f, w, h, p);
                        ui.text(c, "LAST SESSION ERROR (sent to log): " + msg, w * 0.5f, h - uu * 0.017f, uu * 0.019f, Color.rgb(255, 190, 170), Paint.Align.CENTER, false);
                    }
                    if (modePicker) drawModePicker(c, w, h);
                    else if (royaleOpen) drawGoldRoyale(c, w, h);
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
        // phase 1 (0 - 3.2 s): GX Studio emblem; phase 2 (3.0 - 6.0 s): BHARAT BATTLE ROYALE title
        float out1 = t > 2.8f ? Math.max(0f, 1f - (t - 2.8f) / 0.5f) : 1f;
        float a = Math.min(1f, t / 1.0f) * out1;
        if (emblem != null && a > 0f) {
            float k = 0.86f + 0.14f * (1f - (float) Math.pow(1f - Math.min(1f, t / 1.4f), 3));
            float eh = u * 0.62f * k, ew = eh * emblem.getWidth() / (float) emblem.getHeight();
            float cy = h * 0.42f;
            float pulse = 0.6f + 0.4f * (float) Math.sin(t * 3.2f);
            p.setShader(new RadialGradient(w * 0.5f, cy, eh * 0.55f,
                    Color.argb((int) (120 * a * pulse), 255, 140, 30), Color.argb(0, 255, 140, 30), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            dst.set(w * 0.5f - ew * 0.5f, cy - eh * 0.5f, w * 0.5f + ew * 0.5f, cy + eh * 0.5f);
            bp.setAlpha((int) (255 * a));
            c.drawBitmap(emblem, null, dst, bp);
            bp.setAlpha(255);
            if (t > 0.9f && t < 2.2f) {
                float sx = w * 0.5f - ew * 0.5f + ew * ((t - 0.9f) / 1.3f) * 1.4f - ew * 0.2f;
                p.setShader(new LinearGradient(sx - u * 0.06f, 0, sx + u * 0.06f, 0,
                        new int[]{Color.argb(0, 255, 255, 255), Color.argb(90, 255, 240, 200), Color.argb(0, 255, 255, 255)}, null, Shader.TileMode.CLAMP));
                c.drawRect(dst, p);
                p.setShader(null);
            }
            float ta = Math.max(0f, Math.min(1f, (t - 1.2f) / 0.8f)) * out1;
            ui.spaced(c, "GX STUDIO", w * 0.5f, h * 0.83f, u * 0.075f, u * 0.028f, Color.argb((int) (255 * ta), 255, 214, 120));
            float sa = Math.max(0f, Math.min(1f, (t - 2.0f) / 0.5f)) * out1;
            ui.spaced(c, "PRESENTS", w * 0.5f, h * 0.91f, u * 0.026f, u * 0.02f, Color.argb((int) (220 * sa), 200, 210, 225));
        }
        if (t > 3.0f) {
            float k2 = Math.min(1f, (t - 3.0f) / 0.9f);
            float out2 = t > 5.4f ? Math.max(0f, 1f - (t - 5.4f) / 0.6f) : 1f;
            float a2 = k2 * out2;
            p.setShader(new RadialGradient(w * 0.5f, h * 0.48f, u * 0.9f,
                    Color.argb((int) (90 * a2), 255, 120, 20), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            float scale = 1.25f - 0.25f * (1f - (float) Math.pow(1f - k2, 3));
            drawGameTitle(c, w * 0.5f, h * 0.47f, u * 0.13f * scale, a2);
            if (emblem != null) {
                float eh = u * 0.14f, ew = eh * emblem.getWidth() / (float) emblem.getHeight();
                dst.set(w * 0.5f - ew * 0.5f, h * 0.70f, w * 0.5f + ew * 0.5f, h * 0.70f + eh);
                bp.setAlpha((int) (255 * a2));
                bp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
                c.drawBitmap(emblem, null, dst, bp);
                bp.setXfermode(null);
                bp.setAlpha(255);
            }
            ui.spaced(c, "BY GX STUDIO", w * 0.5f, h * 0.92f, u * 0.026f, u * 0.016f, Color.argb((int) (220 * a2), 255, 214, 120));
        }
        if (t > 1.5f) ui.text(c, "TAP TO SKIP", w * 0.97f, h * 0.96f, u * 0.022f, Color.argb(120, 255, 255, 255), Paint.Align.RIGHT, false);
    }

    /** "BHARAT" in a saffron-white-green sweep over "BATTLE ROYALE" in gold. */
    private void drawGameTitle(Canvas c, float cx, float cy, float size, float alpha) {
        if (alpha <= 0f) return;
        tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(size);
        tp.setLetterSpacing(0.08f);
        float tw = tp.measureText("BHARAT");
        int al = (int) (255 * alpha);
        // shadow
        tp.setShader(null);
        tp.setColor(Color.argb((int) (160 * alpha), 0, 0, 0));
        c.drawText("BHARAT", cx + size * 0.04f, cy + size * 0.04f, tp);
        tp.setShader(new LinearGradient(cx - tw * 0.5f, 0, cx + tw * 0.5f, 0,
                new int[]{Color.argb(al, 255, 140, 30), Color.argb(al, 255, 190, 90), Color.argb(al, 255, 255, 255), Color.argb(al, 120, 220, 110), Color.argb(al, 30, 160, 60)},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawText("BHARAT", cx, cy, tp);
        tp.setShader(null);
        tp.setLetterSpacing(0.18f);
        tp.setTextSize(size * 0.42f);
        tp.setColor(Color.argb((int) (160 * alpha), 0, 0, 0));
        c.drawText("BATTLE ROYALE", cx + size * 0.025f, cy + size * 0.62f + size * 0.025f, tp);
        tp.setShader(new LinearGradient(0, cy + size * 0.3f, 0, cy + size * 0.66f,
                Color.argb(al, 255, 236, 160), Color.argb(al, 230, 160, 40), Shader.TileMode.CLAMP));
        c.drawText("BATTLE ROYALE", cx, cy + size * 0.62f, tp);
        tp.setShader(null);
        tp.setLetterSpacing(0f);
        tp.setTypeface(Typeface.DEFAULT);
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

        // header: big GX Studio logo (pulsing glow) + game title
        if (emblem != null) {
            float eh = u * 0.30f, ew = eh * emblem.getWidth() / (float) emblem.getHeight();
            float ex = w * 0.02f, ey = h * 0.02f;
            float pulse = 0.55f + 0.45f * (float) Math.sin(t * 2.6f);
            p.setShader(new RadialGradient(ex + ew * 0.5f, ey + eh * 0.5f, eh * 0.75f,
                    Color.argb((int) (150 * pulse), 255, 140, 30), Color.argb(0, 255, 140, 30), Shader.TileMode.CLAMP));
            c.drawCircle(ex + ew * 0.5f, ey + eh * 0.5f, eh * 0.75f, p);
            p.setShader(null);
            dst.set(ex, ey, ex + ew, ey + eh);
            bp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN)); c.drawBitmap(emblem, null, dst, bp); bp.setXfermode(null);
            ui.spaced(c, "GX STUDIO", ex + ew * 0.5f, ey + eh + u * 0.035f, u * 0.026f, u * 0.012f, UiKit.GOLD);
        }
        drawGameTitle(c, w * 0.5f, h * 0.13f, u * 0.075f, 1f);
        String mode = Level.MODE_NAMES[Math.max(0, Math.min(Level.MODE_NAMES.length - 1, gs.gameMode))];
        String sub = gs.gameMode == Level.MODE_CLASSIC_BR ? "BHARAT  \u2022  2 x 2 KM INDIA  \u2022  100 PLAYERS"
                : Level.MODE_SUBS[Math.max(0, Math.min(Level.MODE_SUBS.length - 1, gs.gameMode))];
        if (gs.lanMatch) sub = "LAN PARTY  \u2022  " + gs.lan.playerCount() + " PLAYERS  \u2022  " + sub;
        ui.text(c, mode, w * 0.97f, h * 0.30f, u * 0.042f, UiKit.GOLD, Paint.Align.RIGHT, false);
        ui.text(c, sub, w * 0.97f, h * 0.355f, u * 0.024f, UiKit.TEXT, Paint.Align.RIGHT, false);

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
        ui.text(c, "BHARAT BATTLE ROYALE  \u2022  GX STUDIO", w * 0.5f, h * 0.97f, u * 0.018f, Color.argb(130, 255, 255, 255), Paint.Align.CENTER, false);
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
        String tick = "BHARAT BATTLE ROYALE v11  \u2022  NEW MAP: BHARAT - INDIA 2x2 KM   \u2022   33 CITIES & THEIR FAMOUS FOOD: VADA PAV, LITTI CHOKHA, JALEBI FAFDA, BIRYANI, DOSA...   \u2022   EAT = HEAL + BUFF   \u2022   TAJ MAHAL, INDIA GATE, CHARMINAR, QUTUB MINAR   \u2022   RAKSHAS BOSSES   \u2022   100+ VEHICLES   \u2022   v11: GX STORE, GEMS, WEAPON SKINS & BUNDLES   ";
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

        // ---- v10 HEROES card
        rHeroCard.set(w * 0.765f, h * 0.142f, w * 0.985f, h * 0.252f);
        c.save();
        if (pressed(rHeroCard)) c.scale(0.96f, 0.96f, rHeroCard.centerX(), rHeroCard.centerY());
        int hc = gs.playerHuman;
        int acc = Color.rgb(Heroes.COL[hc][0], Heroes.COL[hc][1], Heroes.COL[hc][2]);
        ui.panel(c, rHeroCard, u * 0.016f, acc, 0.95f);
        float pr = rHeroCard.height() * 0.4f, pcx = rHeroCard.left + rHeroCard.height() * 0.5f, pcy = rHeroCard.centerY();
        drawPortrait(c, hc, pcx, pcy, pr, acc);
        ui.text(c, "HERO \u2022 " + Heroes.NAME[hc], pcx + pr + u * 0.016f, rHeroCard.top + rHeroCard.height() * 0.42f, u * 0.026f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, Heroes.SKILL[hc] + "  \u2022  TAP TO CHANGE", pcx + pr + u * 0.016f, rHeroCard.top + rHeroCard.height() * 0.76f, u * 0.017f, acc, Paint.Align.LEFT, false);
        c.restore();

        // ---- v7 Gold Royale card + gold balance
        rGoldCard.set(w * 0.765f, h * 0.27f, w * 0.985f, h * 0.465f);
        c.save();
        if (pressed(rGoldCard)) c.scale(0.96f, 0.96f, rGoldCard.centerX(), rGoldCard.centerY());
        ui.panel(c, rGoldCard, u * 0.02f, UiKit.GOLD, 0.95f);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(rGoldCard.left, rGoldCard.top, rGoldCard.right, rGoldCard.bottom,
                new int[]{Color.argb(150, 120, 70, 0), Color.argb(40, 255, 200, 40), Color.argb(150, 120, 70, 0)}, null, Shader.TileMode.CLAMP));
        c.drawRect(rGoldCard.left + 3, rGoldCard.top + 3, rGoldCard.right - 3, rGoldCard.bottom - 3, p);
        p.setShader(null);
        float sh = (t * 0.6f) % 1.6f - 0.3f;      // shine sweep
        p.setColor(Color.argb(60, 255, 255, 230));
        c.save(); c.clipRect(rGoldCard);
        c.rotate(20f, rGoldCard.centerX(), rGoldCard.centerY());
        c.drawRect(rGoldCard.left + rGoldCard.width() * sh, rGoldCard.top - u * 0.1f, rGoldCard.left + rGoldCard.width() * sh + u * 0.03f, rGoldCard.bottom + u * 0.1f, p);
        c.restore();
        for (int k = 0; k < 3; k++) {
            float gx = rGoldCard.left + rGoldCard.height() * (0.3f + k * 0.2f), gy = rGoldCard.centerY() + (float) Math.sin(t * 2f + k * 1.3f) * u * 0.006f;
            drawGem(c, gx, gy + (k == 1 ? -u * 0.01f : u * 0.004f), rGoldCard.height() * (k == 1 ? 0.36f : 0.27f), k == 1 ? 3 : (k == 0 ? 2 : 1));
        }
        ui.text(c, "GX STORE", rGoldCard.left + rGoldCard.height() * 0.95f, rGoldCard.top + rGoldCard.height() * 0.4f, u * 0.034f, UiKit.GOLD, Paint.Align.LEFT, false);
        ui.text(c, String.format(java.util.Locale.US, "%,d GEMS", gs.gold), rGoldCard.left + rGoldCard.height() * 0.95f, rGoldCard.top + rGoldCard.height() * 0.66f, u * 0.022f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, gs.store != null && gs.store.canClaimDaily() ? "\u2605 FREE GEMS READY" : "SKINS \u2022 PETS \u2022 OUTFITS", rGoldCard.left + rGoldCard.height() * 0.95f, rGoldCard.top + rGoldCard.height() * 0.86f, u * 0.015f,
                gs.store != null && gs.store.canClaimDaily() ? UiKit.CYAN : UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        c.restore();
    }

    /** 2D parachute badge in the skin's colours (lobby / lucky draw). */
    private void drawChuteIcon(Canvas c, float cx, float cy, float s, int skin) {
        int cells = 7;
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < cells; i++) {
            float[] col = IslandRenderer.chuteColor(skin, i * 13 / cells, 13, false);
            p.setColor(Color.rgb((int) (Math.min(1f, col[0]) * 255), (int) (Math.min(1f, col[1]) * 255), (int) (Math.min(1f, col[2]) * 255)));
            float a0 = (float) Math.toRadians(-150 + i * 120f / cells), a1 = (float) Math.toRadians(-150 + (i + 1) * 120f / cells);
            path.reset();
            path.moveTo(cx + (float) Math.cos(a0) * s, cy - s * 0.15f + (float) Math.sin(a0) * s * 0.75f);
            path.lineTo(cx + (float) Math.cos(a1) * s, cy - s * 0.15f + (float) Math.sin(a1) * s * 0.75f);
            path.lineTo(cx + (float) Math.cos(a1) * s * 0.62f, cy - s * 0.15f + (float) Math.sin(a1) * s * 0.30f);
            path.lineTo(cx + (float) Math.cos(a0) * s * 0.62f, cy - s * 0.15f + (float) Math.sin(a0) * s * 0.30f);
            path.close();
            c.drawPath(path, p);
        }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, s * 0.025f)); p.setColor(Color.argb(200, 230, 230, 230));
        for (int i = 0; i <= 4; i++) {
            float a = (float) Math.toRadians(-150 + i * 30f);
            c.drawLine(cx + (float) Math.cos(a) * s * 0.85f, cy - s * 0.15f + (float) Math.sin(a) * s * 0.62f, cx, cy + s * 0.7f, p);
        }
        p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(40, 40, 46));
        c.drawCircle(cx, cy + s * 0.72f, s * 0.11f, p);
    }

    /** circular Blender-rendered face portrait (falls back to initial letter). */
    private void drawPortrait(Canvas c, int hero, float cx, float cy, float r, int acc) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(14, 18, 26));
        c.drawCircle(cx, cy, r, p);
        Bitmap b = heroPortrait[hero];
        if (b != null) {
            c.save();
            path.reset(); path.addCircle(cx, cy, r * 0.94f, Path.Direction.CW); c.clipPath(path);
            float bh = r * 2.3f, bw = bh * b.getWidth() / (float) b.getHeight();
            dst.set(cx - bw * 0.5f, cy - bh * 0.45f, cx + bw * 0.5f, cy + bh * 0.55f);
            c.drawBitmap(b, null, dst, bp);
            c.restore();
        } else {
            ui.text(c, Heroes.NAME[hero].substring(0, 1), cx, cy + r * 0.35f, r, acc, Paint.Align.CENTER, false);
        }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, r * 0.08f)); p.setColor(acc);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** v10 hero select: roster grid (left), live 3D hero (centre, drawn by GameView), skill card + buy/select (right). */
    private void drawHeroes(Canvas c, int w, int h) {
        float u = Math.min(w, h), t = gs.clock;
        if (gs.heroPreview < 0) gs.heroPreview = gs.playerHuman;
        int sel = gs.heroPreview;
        p.setShader(new LinearGradient(0, 0, w * 0.36f, 0, Color.argb(225, 4, 6, 12), Color.argb(0, 4, 6, 12), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w * 0.36f, h, p);
        p.setShader(new LinearGradient(w * 0.64f, 0, w, 0, Color.argb(0, 4, 6, 12), Color.argb(225, 4, 6, 12), Shader.TileMode.CLAMP));
        c.drawRect(w * 0.64f, 0, w, h, p);
        p.setShader(null);
        ui.text(c, "HEROES", w * 0.5f, h * 0.1f, u * 0.055f, UiKit.GOLD, Paint.Align.CENTER, false);
        ui.text(c, "20 BHARAT HEROES \u2022 1 ACTIVE SKILL EACH", w * 0.5f, h * 0.15f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        drawGemBalance(c, w * 0.97f, h * 0.09f, u * 0.03f, gs.gold);//
        // ---- roster grid 4 x 5
        float gx0 = w * 0.015f, gy0 = h * 0.165f, gw = w * 0.325f, gh = h * 0.8f;
        float tw = gw / 4f, th = gh / 5f;
        for (int i = 0; i < Heroes.COUNT; i++) {
            int cx = i % 4, cy = i / 4;
            RectF r = rHeroTiles[i];
            r.set(gx0 + cx * tw + tw * 0.04f, gy0 + cy * th + th * 0.04f, gx0 + (cx + 1) * tw - tw * 0.04f, gy0 + (cy + 1) * th - th * 0.04f);
            boolean own = gs.ownsHero(i), isSel = i == sel, eq = i == gs.playerHuman;
            int acc = Color.rgb(Heroes.COL[i][0], Heroes.COL[i][1], Heroes.COL[i][2]);
            c.save();
            if (pressed(r)) c.scale(0.95f, 0.95f, r.centerX(), r.centerY());
            ui.panel(c, r, u * 0.01f, isSel ? acc : 0, isSel ? 1f : 0.8f);
            float pr = Math.min(r.width(), r.height()) * 0.3f;
            drawPortrait(c, i, r.centerX(), r.top + r.height() * 0.38f, pr, own ? acc : Color.rgb(90, 96, 110));
            if (!own) {   // dim locked heroes
                p.setColor(Color.argb(110, 0, 0, 0));
                c.drawCircle(r.centerX(), r.top + r.height() * 0.38f, pr, p);
            }
            ui.text(c, Heroes.NAME[i], r.centerX(), r.top + r.height() * 0.8f, u * 0.0175f, own ? Color.WHITE : UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            String tag = eq ? "IN USE" : (own ? (Heroes.isFree(i) ? "FREE" : "OWNED") : "\u25CF " + Heroes.COST[i]);
            ui.text(c, tag, r.centerX(), r.top + r.height() * 0.96f, u * 0.014f, eq ? UiKit.GOLD : (own ? UiKit.CYAN : Color.rgb(255, 214, 80)), Paint.Align.CENTER, false);
            c.restore();
        }
        // ---- skill card
        int acc = Color.rgb(Heroes.COL[sel][0], Heroes.COL[sel][1], Heroes.COL[sel][2]);
        RectF card = rf; card.set(w * 0.675f, h * 0.2f, w * 0.985f, h * 0.7f);
        ui.panel(c, card, u * 0.02f, acc, 0.95f);
        float lx = card.left + u * 0.03f;
        ui.text(c, Heroes.NAME[sel], lx, card.top + u * 0.07f, u * 0.05f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, Heroes.TITLE[sel].toUpperCase(), lx, card.top + u * 0.105f, u * 0.02f, acc, Paint.Align.LEFT, false);
        float sy = card.top + u * 0.17f;
        drawSkillIcon(c, Heroes.SK[sel], lx + u * 0.035f, sy + u * 0.02f, u * 0.035f, acc, true);
        ui.text(c, "ACTIVE SKILL", lx + u * 0.085f, sy + u * 0.005f, u * 0.016f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        ui.text(c, Heroes.SKILL[sel], lx + u * 0.085f, sy + u * 0.04f, u * 0.03f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, Heroes.DESC[sel], lx, sy + u * 0.11f, u * 0.021f, UiKit.TEXT, Paint.Align.LEFT, false);
        ui.text(c, "COOLDOWN  " + (int) Heroes.CD[sel] + "s" + (Heroes.DUR[sel] > 0 ? "   \u2022   DURATION  " + (int) Heroes.DUR[sel] + "s" : ""),
                lx, sy + u * 0.16f, u * 0.019f, UiKit.CYAN, Paint.Align.LEFT, false);
        // ---- action button
        rHeroAction.set(w * 0.695f, h * 0.74f, w * 0.985f, h * 0.92f);
        boolean own = gs.ownsHero(sel), eq = sel == gs.playerHuman;
        if (eq) ui.darkButton(c, rHeroAction, "SELECTED", UiKit.GOLD, pressed(rHeroAction), true);
        else if (own) ui.goldButton(c, rHeroAction, "SELECT", Heroes.NAME[sel], t, pressed(rHeroAction));
        else ui.goldButton(c, rHeroAction, "BUY  " + Heroes.COST[sel] + " GEMS", gs.gold >= Heroes.COST[sel] ? "UNLOCK HERO" : "NEED " + (Heroes.COST[sel] - gs.gold) + " MORE GEMS", t, pressed(rHeroAction));
        if (heroMsg != null && heroMsgT > t) ui.text(c, heroMsg, w * 0.5f, h * 0.95f, u * 0.026f, UiKit.GOLD, Paint.Align.CENTER, false);
        // ---- v11 complexion picker (BGMI-style), applies live to the 3D preview + in match
        {
            int nT = GameState.SKIN_TONES.length;
            float sw = u * 0.058f, gap = u * 0.014f, tot = nT * sw + (nT - 1) * gap, x0 = w * 0.5f - tot * 0.5f, y0 = h * 0.775f;
            RectF bar = new RectF(x0 - u * 0.02f, y0 - u * 0.05f, x0 + tot + u * 0.02f, y0 + sw + u * 0.032f);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(170, 6, 9, 16)); c.drawRoundRect(bar, u * 0.02f, u * 0.02f, p);
            ui.text(c, "COMPLEXION \u2022 " + GameState.SKIN_TONE_NAMES[gs.complexion], w * 0.5f, y0 - u * 0.016f, u * 0.018f, UiKit.GOLD, Paint.Align.CENTER, false);
            for (int k = 0; k < nT; k++) {
                RectF r = rTone[k];
                r.set(x0 + k * (sw + gap), y0, x0 + k * (sw + gap) + sw, y0 + sw);
                float[] m = GameState.SKIN_TONES[k];
                int col = Color.rgb(Math.min(255, (int) (206 * m[0])), Math.min(255, (int) (150 * m[1])), Math.min(255, (int) (116 * m[2])));
                float rr = sw * 0.5f * (pressed(r) ? 0.9f : 1f);
                p.setStyle(Paint.Style.FILL); p.setAlpha(255);
                p.setShader(new RadialGradient(r.centerX() - rr * 0.3f, r.centerY() - rr * 0.3f, rr * 1.3f, new int[]{Color.argb(255, Math.min(255, Color.red(col) + 40), Math.min(255, Color.green(col) + 35), Math.min(255, Color.blue(col) + 30)), col}, null, Shader.TileMode.CLAMP));
                c.drawCircle(r.centerX(), r.centerY(), rr, p); p.setShader(null);
                if (k == 0) ui.text(c, "A", r.centerX(), r.centerY() + u * 0.008f, u * 0.022f, Color.argb(200, 40, 30, 20), Paint.Align.CENTER, false);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u * (k == gs.complexion ? 0.006f : 0.002f));
                p.setColor(k == gs.complexion ? UiKit.GOLD : Color.argb(120, 255, 255, 255));
                c.drawCircle(r.centerX(), r.centerY(), rr + u * 0.004f, p); p.setStyle(Paint.Style.FILL);
            }
        }
        ui.text(c, "DRAG TO ROTATE", w * 0.5f, h * 0.73f, u * 0.016f, Color.argb(150, 255, 255, 255), Paint.Align.CENTER, false);
        rHeroBack.set(w * 0.02f, h * 0.025f, w * 0.13f, h * 0.115f);
        ui.darkButton(c, rHeroBack, "BACK", UiKit.TEXT, pressed(rHeroBack), false);
    }

    /** simple vector glyph per skill family. */
    private void drawSkillIcon(Canvas c, int kind, float cx, float cy, float r, int col, boolean ring) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(200, 10, 14, 22));
        if (ring) c.drawCircle(cx, cy, r, p);
        p.setColor(col);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.14f);
        if (ring) c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL);
        float s = r * 0.5f;
        switch (kind) {
            case Heroes.SK_HEAL: case Heroes.SK_SANJEEVANI: case Heroes.SK_LANGAR: case Heroes.SK_LIFESTEAL:
                c.drawRect(cx - s * 0.28f, cy - s, cx + s * 0.28f, cy + s, p); c.drawRect(cx - s, cy - s * 0.28f, cx + s, cy + s * 0.28f, p); break;
            case Heroes.SK_IRON: case Heroes.SK_REPAIR:
                path.reset(); path.moveTo(cx, cy - s); path.lineTo(cx + s * 0.85f, cy - s * 0.6f); path.lineTo(cx + s * 0.7f, cy + s * 0.4f);
                path.lineTo(cx, cy + s); path.lineTo(cx - s * 0.7f, cy + s * 0.4f); path.lineTo(cx - s * 0.85f, cy - s * 0.6f); path.close(); c.drawPath(path, p); break;
            case Heroes.SK_RUSH: case Heroes.SK_SPRINT: case Heroes.SK_SMOKE: case Heroes.SK_LEAP:
                for (int k = 0; k < 2; k++) { float o = (k - 0.5f) * s * 0.9f; path.reset(); path.moveTo(cx - s * 0.5f + o, cy - s);
                    path.lineTo(cx + s * 0.5f + o, cy); path.lineTo(cx - s * 0.5f + o, cy + s); path.lineTo(cx - s * 0.15f + o, cy); path.close(); c.drawPath(path, p); }
                break;
            case Heroes.SK_FORT: case Heroes.SK_RING:
                for (int k = -1; k <= 1; k++) c.drawRect(cx + k * s * 0.7f - s * 0.3f, cy - s * 0.8f, cx + k * s * 0.7f + s * 0.3f, cy + s * 0.8f, p); break;
            case Heroes.SK_SCAN: case Heroes.SK_DECOY: case Heroes.SK_GHOST:
                rf2.set(cx - s, cy - s * 0.55f, cx + s, cy + s * 0.55f); c.drawOval(rf2, p);
                p.setColor(Color.rgb(10, 14, 22)); c.drawCircle(cx, cy, s * 0.35f, p); break;
            case Heroes.SK_EMP:
                path.reset(); path.moveTo(cx + s * 0.2f, cy - s); path.lineTo(cx - s * 0.5f, cy + s * 0.1f); path.lineTo(cx, cy + s * 0.1f);
                path.lineTo(cx - s * 0.2f, cy + s); path.lineTo(cx + s * 0.5f, cy - s * 0.1f); path.lineTo(cx, cy - s * 0.1f); path.close(); c.drawPath(path, p); break;
            default:   // rage / rapid / hitman / airstrike: crosshair
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.12f);
                c.drawCircle(cx, cy, s * 0.7f, p);
                c.drawLine(cx - s, cy, cx + s, cy, p); c.drawLine(cx, cy - s, cx, cy + s, p);
                p.setStyle(Paint.Style.FILL);
        }
    }


    // ================================================================ v11 GX STORE
    private boolean storeOpen = false;
    private int stTab = Store.CAT_FEATURED, stPage = 0, stRarity = -1, stWeapon = -1;
    private Store.Item stSel = null;
    private String stMsg = null; private float stMsgT = 0f;
    private final RectF rStBack = new RectF(), rStAction = new RectF(), rStPrev = new RectF(), rStNext = new RectF(),
            rStClaim = new RectF(), rStRoyale = new RectF(), rStUnequip = new RectF();
    private final RectF[] rStTabs = newRects(8), rStRar = newRects(6), rStWpn = newRects(6), rStCards = newRects(8);
    private final Bitmap[] gemIcon = new Bitmap[5];
    private java.util.List<Store.Item> stList = new java.util.ArrayList<Store.Item>();
    private static final String[] GEM_TIER = {"BRONZE", "SILVER", "GOLD", "DIAMOND", "stack"};
    private static final int[] GEM_RGB = {Color.rgb(230, 140, 70), Color.rgb(200, 214, 230), Color.rgb(255, 200, 60), Color.rgb(90, 200, 255)};

    private static RectF[] newRects(int n) { RectF[] r = new RectF[n]; for (int i = 0; i < n; i++) r[i] = new RectF(); return r; }

    private void loadGemIcons(android.content.res.AssetManager am) {
        for (int i = 0; i < 5; i++) gemIcon[i] = GxAssets.loadBitmap(am, "ui/gem_" + GEM_TIER[i].toLowerCase(java.util.Locale.US) + ".png");
    }

    /** gem tier for an amount (pickups / rewards): bronze < 60, silver < 120, gold < 250, diamond above */
    public static int gemTier(int v) { return v < 60 ? 0 : v < 120 ? 1 : v < 250 ? 2 : 3; }

    /** Blender-rendered GX gem icon (falls back to a vector gem if the png is missing). tier 4 = stack */
    private void drawGem(Canvas c, float cx, float cy, float s, int tier) {
        Bitmap b = gemIcon[Math.max(0, Math.min(4, tier))];
        if (b != null) {
            rf2.set(cx - s, cy - s, cx + s, cy + s);
            c.drawBitmap(b, null, rf2, bp);
            return;
        }
        int col = GEM_RGB[Math.min(3, tier)];
        Path g = new Path();
        g.moveTo(cx - s * 0.8f, cy - s * 0.2f); g.lineTo(cx - s * 0.45f, cy - s * 0.6f); g.lineTo(cx + s * 0.45f, cy - s * 0.6f);
        g.lineTo(cx + s * 0.8f, cy - s * 0.2f); g.lineTo(cx, cy + s * 0.75f); g.close();
        p.setStyle(Paint.Style.FILL); p.setColor(col); c.drawPath(g, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(s * 0.06f); p.setColor(Color.argb(160, 255, 255, 255)); c.drawPath(g, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** gem balance pill (icon + amount) right-aligned at (rx, cy) */
    private void drawGemBalance(Canvas c, float rx, float cy, float size, int amount) {
        String s = String.format(java.util.Locale.US, "%,d", amount);
        tpMeasure.setTextSize(size);
        float tw = tpMeasure.measureText(s);
        rf.set(rx - tw - size * 2.4f, cy - size * 0.85f, rx, cy + size * 0.85f);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(200, 8, 14, 26));
        c.drawRoundRect(rf, size, size, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * 0.08f); p.setColor(Color.argb(200, 90, 200, 255));
        c.drawRoundRect(rf, size, size, p); p.setStyle(Paint.Style.FILL);
        drawGem(c, rf.left + size * 1.05f, cy, size * 1.05f, 3);
        ui.text(c, s, rx - size * 0.55f, cy + size * 0.36f, size, Color.WHITE, Paint.Align.RIGHT, false);
    }
    private final Paint tpMeasure = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int rarityCol(int r) { int[] k = Store.RARITY_RGB[r]; return Color.rgb(k[0], k[1], k[2]); }

    private void openStore(int tab) {
        storeOpen = true; stTab = tab; stPage = 0; stRarity = -1; stWeapon = -1; stSel = null;
        if (gs.sound != null) gs.sound.uiOpen();
    }

    private void refreshStoreList() {
        Store st = gs.store;
        if (stTab == Store.CAT_FEATURED) stList = new java.util.ArrayList<Store.Item>(st.deals());
        else if (stTab == Store.CAT_GEMS) stList = new java.util.ArrayList<Store.Item>();
        else stList = st.list(stTab, stRarity, stWeapon);
        int pages = Math.max(1, (stList.size() + 7) / 8);
        if (stPage >= pages) stPage = pages - 1;
        if (stSel != null && stSel.cat != stTab && stTab != Store.CAT_FEATURED) stSel = null;
        if (stSel == null && !stList.isEmpty()) stSel = stList.get(0);
    }

    /** item artwork inside rect r */
    private void drawItemArt(Canvas c, Store.Item it, RectF r, float t) {
        float cx = r.centerX(), cy = r.centerY(), s = Math.min(r.width(), r.height());
        int rc = rarityCol(it.rarity);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, s * 0.62f, new int[]{Color.argb(120, Color.red(rc), Color.green(rc), Color.blue(rc)), Color.argb(0, 0, 0, 0)}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, s * 0.62f, p); p.setShader(null);
        switch (it.cat) {
            case Store.CAT_WSKIN: drawSkinnedGun(c, it.a, it.b, cx, cy, s * 0.92f, t); break;
            case Store.CAT_CHUTE: drawChuteIcon(c, cx, cy, s * 0.36f, it.a); break;
            case Store.CAT_HERO: {
                Bitmap b = heroPortrait[it.a];
                if (b != null) { rf2.set(cx - s * 0.4f, cy - s * 0.4f, cx + s * 0.4f, cy + s * 0.4f); c.drawBitmap(b, null, rf2, bp); }
                break;
            }
            case Store.CAT_BUNDLE: {
                Store.Item ch = null, gun = null;
                for (String id : it.bundle) { Store.Item q = gs.store.byId(id); if (q == null) continue; if (q.cat == Store.CAT_CHUTE && ch == null) ch = q; if (q.cat == Store.CAT_WSKIN && gun == null) gun = q; }
                if (ch != null) drawChuteIcon(c, cx - s * 0.18f, cy - s * 0.1f, s * 0.26f, ch.a);
                if (gun != null) drawSkinnedGun(c, gun.a, gun.b, cx + s * 0.08f, cy + s * 0.16f, s * 0.7f, t);
                break;
            }
            default:
                if (itemArt != null) itemArt.draw(c, it, r, t);
                else drawGem(c, cx, cy, s * 0.3f, Math.min(3, it.rarity));
        }
    }

    /** later systems (wardrobe / pets) plug their card art in here */
    public interface ItemArt { void draw(Canvas c, Store.Item it, RectF r, float t); }
    public ItemArt itemArt = null;

    private final Paint gunPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /** weapon icon with the skin finish applied (multiply tint + animated sheen) */
    private void drawSkinnedGun(Canvas c, int w, int skin, float cx, float cy, float s, float t) {
        Bitmap b = wpnIcons[Math.max(0, Math.min(4, w))];
        float[] fin = Store.finish(skin, t);
        int col = Color.rgb(clamp255(fin[0] * 150f + fin[3] * 120f), clamp255(fin[1] * 150f + fin[3] * 120f), clamp255(fin[2] * 150f + fin[3] * 120f));
        float hh = s * 0.42f, ww = hh * (b != null ? b.getWidth() / (float) b.getHeight() : 2.4f);
        if (ww > s * 0.95f) { hh *= s * 0.95f / ww; ww = s * 0.95f; }
        rf2.set(cx - ww * 0.5f, cy - hh * 0.5f, cx + ww * 0.5f, cy + hh * 0.5f);
        if (b == null) { p.setColor(col); c.drawRoundRect(rf2, hh * 0.2f, hh * 0.2f, p); return; }
        gunPaint.setColorFilter(skin == 0 ? null : new android.graphics.LightingColorFilter(col, fin[3] > 0.1f ? Color.rgb(clamp255(fin[3] * 90f * fin[0]), clamp255(fin[3] * 90f * fin[1]), clamp255(fin[3] * 90f * fin[2])) : 0));
        c.drawBitmap(b, null, rf2, gunPaint);
        gunPaint.setColorFilter(null);
    }
    private static int clamp255(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }

    private void drawStore(Canvas c, int w, int h) {
        float u = Math.min(w, h), t = gs.clock;
        Store st = gs.store;
        refreshStoreList();
        // backdrop
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, 0, w, h, new int[]{Color.rgb(8, 12, 26), Color.rgb(18, 10, 34), Color.rgb(4, 18, 30)}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p); p.setShader(null);
        p.setColor(Color.argb(18, 120, 200, 255));
        for (int i = -4; i < 30; i++) { float x = i * u * 0.12f + (t * 6f % (u * 0.12f)); c.drawLine(x, 0, x - h * 0.6f, h, p); }
        // header
        rStBack.set(w * 0.015f, h * 0.03f, w * 0.115f, h * 0.115f);
        ui.darkButton(c, rStBack, "BACK", UiKit.TEXT, pressed(rStBack), false);
        drawGem(c, w * 0.15f, h * 0.072f, u * 0.042f, 4);
        ui.text(c, "GX STORE", w * 0.18f, h * 0.088f, u * 0.05f, UiKit.GOLD, Paint.Align.LEFT, false);
        drawGemBalance(c, w * 0.985f, h * 0.072f, u * 0.03f, gs.gold);
        boolean canClaim = st.canClaimDaily();
        tpMeasure.setTextSize(u * 0.03f);
        float balW = tpMeasure.measureText(String.format(java.util.Locale.US, "%,d", gs.gold)) + u * 0.075f;
        rStClaim.set(w * 0.985f - balW - u * 0.26f, h * 0.035f, w * 0.985f - balW - u * 0.02f, h * 0.11f);
        if (canClaim) ui.goldButton(c, rStClaim, "FREE +" + Store.DAILY_GEMS, "DAILY GEMS", t, pressed(rStClaim));
        else {
            int s = Store.secondsToReset();
            ui.darkButton(c, rStClaim, String.format(java.util.Locale.US, "NEXT %02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60), UiKit.TEXT_DIM, false, false);
        }
        // tabs (left rail)
        float ty = h * 0.15f, th = (h * 0.83f) / 8f;
        for (int i = 0; i < 8; i++) {
            RectF r = rStTabs[i];
            r.set(w * 0.015f, ty + i * th, w * 0.165f, ty + (i + 1) * th - u * 0.01f);
            boolean on = stTab == i;
            ui.panel(c, r, u * 0.012f, on ? UiKit.GOLD : 0, on ? 1f : (pressed(r) ? 0.95f : 0.7f));
            if (on) { p.setColor(UiKit.GOLD); c.drawRect(r.left, r.top + u * 0.01f, r.left + u * 0.007f, r.bottom - u * 0.01f, p); }
            ui.text(c, Store.TABS[i], r.left + u * 0.03f, r.centerY() + u * 0.009f, u * 0.0215f, on ? Color.WHITE : UiKit.TEXT_DIM, Paint.Align.LEFT, false);
            int cat = i;
            if (cat != Store.CAT_FEATURED && cat != Store.CAT_GEMS) {
                int tot = st.count(cat);
                if (tot > 0) ui.text(c, st.ownedCount(cat) + "/" + tot, r.right - u * 0.015f, r.centerY() + u * 0.008f, u * 0.015f, UiKit.TEXT_DIM, Paint.Align.RIGHT, false);
            }
        }
        // content area
        float cx0 = w * 0.18f, cx1 = w * 0.665f, cy0 = h * 0.15f;
        for (RectF r : rStRar) r.setEmpty();
        for (RectF r : rStWpn) r.setEmpty();
        for (RectF r : rStCards) r.setEmpty();
        rStRoyale.setEmpty(); rStPrev.setEmpty(); rStNext.setEmpty();
        if (stTab == Store.CAT_GEMS) { drawGemsTab(c, w, h, cx0, cy0, cx1, u, t); drawStoreMsg(c, w, h, u); return; }
        float gridTop = cy0;
        if (stTab == Store.CAT_FEATURED) {
            // GX Royale banner + deal header
            rStRoyale.set(cx0, cy0, cx1, cy0 + h * 0.2f);
            c.save();
            if (pressed(rStRoyale)) c.scale(0.98f, 0.98f, rStRoyale.centerX(), rStRoyale.centerY());
            ui.panel(c, rStRoyale, u * 0.02f, UiKit.GOLD, 0.95f);
            p.setShader(new LinearGradient(rStRoyale.left, 0, rStRoyale.right, 0, new int[]{Color.argb(170, 140, 60, 0), Color.argb(60, 255, 210, 60), Color.argb(170, 30, 80, 160)}, null, Shader.TileMode.CLAMP));
            c.drawRect(rStRoyale.left + 3, rStRoyale.top + 3, rStRoyale.right - 3, rStRoyale.bottom - 3, p); p.setShader(null);
            for (int k = 0; k < 4; k++) drawGem(c, rStRoyale.left + rStRoyale.height() * (0.5f + k * 0.42f), rStRoyale.centerY() + (float) Math.sin(t * 2f + k) * u * 0.008f, rStRoyale.height() * 0.3f, k);
            float tx = rStRoyale.left + rStRoyale.height() * 2.25f;
            ui.text(c, "GX ROYALE LUCKY DRAW", tx, rStRoyale.top + rStRoyale.height() * 0.42f, u * 0.036f, UiKit.GOLD, Paint.Align.LEFT, false);
            ui.text(c, "SPIN FOR PREMIUM PARACHUTES & GEMS \u2022 " + GameState.ROYALE_COST + " GEMS / SPIN", tx, rStRoyale.top + rStRoyale.height() * 0.7f, u * 0.019f, Color.WHITE, Paint.Align.LEFT, false);
            c.restore();
            int s = Store.secondsToReset();
            ui.text(c, "DAILY DEALS", cx0, cy0 + h * 0.255f, u * 0.028f, Color.WHITE, Paint.Align.LEFT, false);
            ui.text(c, String.format(java.util.Locale.US, "REFRESH IN %02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60), cx1, cy0 + h * 0.255f, u * 0.019f, UiKit.CYAN, Paint.Align.RIGHT, false);
            gridTop = cy0 + h * 0.28f;
        } else {
            // rarity filter chips
            float fx = cx0, fh = h * 0.065f;
            String[] lab = {"ALL", "COMMON", "RARE", "EPIC", "LEGEND", "MYTHIC"};
            float fw = (cx1 - cx0) / 6f;
            for (int i = 0; i < 6; i++) {
                RectF r = rStRar[i];
                r.set(fx + i * fw, cy0, fx + (i + 1) * fw - u * 0.008f, cy0 + fh);
                boolean on = stRarity == i - 1;
                int col = i == 0 ? UiKit.TEXT : rarityCol(i - 1);
                ui.panel(c, r, u * 0.008f, on ? col : 0, on ? 1f : 0.6f);
                ui.text(c, lab[i], r.centerX(), r.centerY() + u * 0.007f, u * 0.0175f, on ? col : UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            }
            gridTop = cy0 + fh + u * 0.015f;
            if (stTab == Store.CAT_WSKIN) {
                String[] wl = {"ALL GUNS", "G18", "M1887", "MP40", "SCAR", "AWM"};
                for (int i = 0; i < 6; i++) {
                    RectF r = rStWpn[i];
                    r.set(fx + i * fw, gridTop, fx + (i + 1) * fw - u * 0.008f, gridTop + fh);
                    boolean on = stWeapon == i - 1;
                    ui.panel(c, r, u * 0.008f, on ? UiKit.CYAN : 0, on ? 1f : 0.6f);
                    ui.text(c, wl[i], r.centerX(), r.centerY() + u * 0.007f, u * 0.0175f, on ? UiKit.CYAN : UiKit.TEXT_DIM, Paint.Align.CENTER, false);
                }
                gridTop += fh + u * 0.015f;
            }
        }
        // card grid 4 x 2
        float gridBot = h * 0.88f;
        float cw = (cx1 - cx0) / 4f, ch = (gridBot - gridTop) / 2f;
        int start = stPage * 8;
        if (stList.isEmpty()) {
            ui.text(c, stTab == Store.CAT_OUTFIT || stTab == Store.CAT_PET ? "NEW COLLECTION ARRIVING IN THE NEXT DROP" : "NOTHING MATCHES THIS FILTER",
                    (cx0 + cx1) * 0.5f, (gridTop + gridBot) * 0.5f, u * 0.026f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        }
        for (int k = 0; k < 8 && start + k < stList.size(); k++) {
            Store.Item it = stList.get(start + k);
            RectF r = rStCards[k];
            int col = k % 4, row = k / 4;
            r.set(cx0 + col * cw, gridTop + row * ch, cx0 + (col + 1) * cw - u * 0.012f, gridTop + (row + 1) * ch - u * 0.012f);
            drawStoreCard(c, it, r, it == stSel, u, t);
        }
        // pager
        int pages = Math.max(1, (stList.size() + 7) / 8);
        if (pages > 1) {
            rStPrev.set(cx0, h * 0.895f, cx0 + w * 0.08f, h * 0.975f);
            rStNext.set(cx1 - w * 0.08f, h * 0.895f, cx1, h * 0.975f);
            ui.darkButton(c, rStPrev, "\u25C0", stPage > 0 ? UiKit.TEXT : UiKit.TEXT_DIM, pressed(rStPrev), false);
            ui.darkButton(c, rStNext, "\u25B6", stPage < pages - 1 ? UiKit.TEXT : UiKit.TEXT_DIM, pressed(rStNext), false);
            ui.text(c, "PAGE " + (stPage + 1) + " / " + pages + "  \u2022  " + stList.size() + " ITEMS", (cx0 + cx1) * 0.5f, h * 0.945f, u * 0.02f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        }
        drawStorePreview(c, w, h, u, t);
        drawStoreMsg(c, w, h, u);
    }

    private void drawStoreCard(Canvas c, Store.Item it, RectF r, boolean sel, float u, float t) {
        Store st = gs.store;
        int rc = rarityCol(it.rarity);
        boolean own = st.owns(it), eq = own && st.equipped(it);
        c.save();
        if (pressed(r)) c.scale(0.96f, 0.96f, r.centerX(), r.centerY());
        ui.panel(c, r, u * 0.012f, sel ? UiKit.GOLD : rc, sel ? 1f : 0.85f);
        // rarity strip
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, r.bottom - r.height() * 0.3f, 0, r.bottom, new int[]{Color.argb(0, 0, 0, 0), Color.argb(150, Color.red(rc), Color.green(rc), Color.blue(rc))}, null, Shader.TileMode.CLAMP));
        c.drawRect(r.left + 2, r.bottom - r.height() * 0.3f, r.right - 2, r.bottom - 2, p); p.setShader(null);
        p.setColor(rc); c.drawRect(r.left + u * 0.01f, r.bottom - u * 0.006f, r.right - u * 0.01f, r.bottom - 2, p);
        rf.set(r.left, r.top + r.height() * 0.06f, r.right, r.top + r.height() * 0.66f);
        drawItemArt(c, it, new RectF(rf), t);
        String nm = it.name.length() > 20 ? it.name.substring(0, 19) + "\u2026" : it.name;
        ui.text(c, nm, r.centerX(), r.top + r.height() * 0.75f, u * 0.0165f, Color.WHITE, Paint.Align.CENTER, false);
        int d = st.dealDiscount(it);
        if (own) ui.text(c, eq ? "\u2713 EQUIPPED" : "OWNED", r.centerX(), r.top + r.height() * 0.9f, u * 0.017f, eq ? UiKit.GOLD : UiKit.CYAN, Paint.Align.CENTER, false);
        else {
            String pr = String.format(java.util.Locale.US, "%,d", st.price(it));
            tpMeasure.setTextSize(u * 0.02f);
            float tw = tpMeasure.measureText(pr);
            drawGem(c, r.centerX() - tw * 0.5f - u * 0.016f, r.top + r.height() * 0.875f, u * 0.017f, 3);
            ui.text(c, pr, r.centerX() + u * 0.006f, r.top + r.height() * 0.9f, u * 0.02f, gs.gold >= st.price(it) ? Color.WHITE : Color.rgb(255, 120, 110), Paint.Align.CENTER, false);
        }
        ui.text(c, Store.RARITY[it.rarity], r.left + u * 0.012f, r.top + u * 0.026f, u * 0.0125f, rc, Paint.Align.LEFT, false);
        if (d > 0 && !own) {
            rf.set(r.right - u * 0.075f, r.top + u * 0.008f, r.right - u * 0.008f, r.top + u * 0.04f);
            p.setColor(Color.rgb(230, 40, 60)); c.drawRoundRect(rf, u * 0.01f, u * 0.01f, p);
            ui.text(c, "-" + d + "%", rf.centerX(), rf.centerY() + u * 0.007f, u * 0.018f, Color.WHITE, Paint.Align.CENTER, false);
        }
        c.restore();
    }

    private void drawStorePreview(Canvas c, int w, int h, float u, float t) {
        Store st = gs.store;
        RectF pan = new RectF(w * 0.68f, h * 0.15f, w * 0.985f, h * 0.975f);
        rStAction.setEmpty(); rStUnequip.setEmpty();
        if (stSel == null) { ui.panel(c, pan, u * 0.02f, 0, 0.6f); return; }
        Store.Item it = stSel;
        int rc = rarityCol(it.rarity);
        ui.panel(c, pan, u * 0.02f, rc, 0.95f);
        // stage
        RectF stage = new RectF(pan.left + u * 0.02f, pan.top + u * 0.02f, pan.right - u * 0.02f, pan.top + pan.height() * 0.5f);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, stage.top, 0, stage.bottom, new int[]{Color.argb(140, Color.red(rc) / 3, Color.green(rc) / 3, Color.blue(rc) / 3), Color.argb(200, 6, 8, 14)}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(stage, u * 0.015f, u * 0.015f, p); p.setShader(null);
        p.setColor(Color.argb(60, Color.red(rc), Color.green(rc), Color.blue(rc)));
        c.drawOval(stage.centerX() - stage.width() * 0.35f, stage.bottom - stage.height() * 0.16f, stage.centerX() + stage.width() * 0.35f, stage.bottom - stage.height() * 0.04f, p);
        c.save();
        float bob = (float) Math.sin(t * 1.8f) * u * 0.008f;
        c.translate(0, bob);
        drawItemArt(c, it, stage, t);
        c.restore();
        // info
        float x = pan.left + u * 0.03f, y = stage.bottom + u * 0.05f;
        ui.text(c, Store.RARITY[it.rarity], x, y, u * 0.018f, rc, Paint.Align.LEFT, false);
        ui.text(c, it.name, x, y + u * 0.045f, u * (it.name.length() > 18 ? 0.026f : 0.032f), Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, it.desc, x, y + u * 0.08f, u * 0.0165f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        if (it.cat == Store.CAT_BUNDLE) {
            int sum = 0; for (String id : it.bundle) { Store.Item q = st.byId(id); if (q != null) sum += q.price; }
            ui.text(c, it.bundle.length + " ITEMS \u2022 WORTH " + String.format(java.util.Locale.US, "%,d", sum) + " GEMS", x, y + u * 0.11f, u * 0.017f, UiKit.CYAN, Paint.Align.LEFT, false);
        } else if (it.cat == Store.CAT_WSKIN) {
            ui.text(c, "EQUIPPED ON " + Store.WEAPON_SHORT[it.a] + ": " + Store.WSKIN_NAME[st.equippedSkin(it.a)], x, y + u * 0.11f, u * 0.017f, UiKit.CYAN, Paint.Align.LEFT, false);
        }
        // action
        boolean own = st.owns(it), eq = own && st.equipped(it);
        rStAction.set(pan.left + u * 0.03f, pan.bottom - u * 0.115f, pan.right - u * 0.03f, pan.bottom - u * 0.03f);
        if (eq) {
            if (it.cat == Store.CAT_WSKIN && it.b != 0) {
                rStUnequip.set(rStAction);
                rStAction.setEmpty();
                ui.darkButton(c, rStUnequip, "\u2713 EQUIPPED \u2022 TAP TO REMOVE", UiKit.GOLD, pressed(rStUnequip), true);
            } else ui.darkButton(c, rStAction, "\u2713 EQUIPPED", UiKit.GOLD, false, true);
        } else if (own) ui.darkButton(c, rStAction, "EQUIP", UiKit.CYAN, pressed(rStAction), true);
        else {
            int pr = st.price(it), d = st.dealDiscount(it);
            String sub = gs.gold >= pr ? (d > 0 ? "DEAL -" + d + "%  (WAS " + it.price + ")" : "TAP TO BUY & EQUIP") : "NEED " + (pr - gs.gold) + " MORE GEMS";
            ui.goldButton(c, rStAction, "BUY  " + String.format(java.util.Locale.US, "%,d", pr), sub, t, pressed(rStAction));
            drawGem(c, rStAction.left + rStAction.height() * 0.55f, rStAction.centerY(), rStAction.height() * 0.42f, 3);
        }
    }

    private void drawGemsTab(Canvas c, int w, int h, float cx0, float cy0, float cx1, float u, float t) {
        Store st = gs.store;
        ui.text(c, "GX GEMS", cx0, cy0 + u * 0.04f, u * 0.036f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, "Collect gems in matches - spend them on outfits, skins, pets, heroes & parachutes. No real money, ever.", cx0, cy0 + u * 0.075f, u * 0.0175f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
        String[] how = {"LOOT PICKUPS \u2022 HOUSES & STALLS", "BIG PICKUPS \u2022 CRATES & RAKSHAS LOOT", "MATCH REWARD \u2022 KILLS + PLACEMENT", "BRAVO WIN \u2022 +300 \u2022 RAKSHAS KILL +250"};
        String[] val = {"40 - 59", "60 - 119", "120 - 249", "250+"};
        float top = cy0 + u * 0.11f, cw = (w * 0.985f - cx0) / 4f, chh = h * 0.42f;
        for (int k = 0; k < 4; k++) {
            RectF r = new RectF(cx0 + k * cw, top, cx0 + (k + 1) * cw - u * 0.015f, top + chh);
            ui.panel(c, r, u * 0.015f, GEM_RGB[k], 0.9f);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(r.centerX(), r.top + chh * 0.4f, chh * 0.4f, new int[]{Color.argb(110, Color.red(GEM_RGB[k]), Color.green(GEM_RGB[k]), Color.blue(GEM_RGB[k])), 0}, null, Shader.TileMode.CLAMP));
            c.drawCircle(r.centerX(), r.top + chh * 0.4f, chh * 0.4f, p); p.setShader(null);
            drawGem(c, r.centerX(), r.top + chh * 0.4f + (float) Math.sin(t * 2.2f + k) * u * 0.01f, chh * 0.3f, k);
            ui.text(c, GEM_TIER[k] + " GEM", r.centerX(), r.top + chh * 0.8f, u * 0.026f, GEM_RGB[k], Paint.Align.CENTER, false);
            ui.text(c, val[k] + " GEMS", r.centerX(), r.top + chh * 0.88f, u * 0.019f, Color.WHITE, Paint.Align.CENTER, false);
            ui.text(c, how[k], r.centerX(), r.top + chh * 0.95f, u * 0.0125f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        }
        RectF bx = new RectF(cx0, top + chh + u * 0.03f, w * 0.985f, h * 0.975f);
        ui.panel(c, bx, u * 0.015f, UiKit.GOLD, 0.9f);
        drawGem(c, bx.left + bx.height() * 0.55f, bx.centerY(), bx.height() * 0.4f, 4);
        float tx = bx.left + bx.height() * 1.15f;
        ui.text(c, "DAILY FREE GEMS \u2022 +" + Store.DAILY_GEMS, tx, bx.top + bx.height() * 0.32f, u * 0.03f, UiKit.GOLD, Paint.Align.LEFT, false);
        ui.text(c, "Come back every day - deals refresh and a free gem pack waits for you.", tx, bx.top + bx.height() * 0.52f, u * 0.0175f, Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, "LAST MATCH: +" + gs.lastGoldAward + " GEMS", tx, bx.top + bx.height() * 0.72f, u * 0.0175f, UiKit.CYAN, Paint.Align.LEFT, false);
    }

    private void drawStoreMsg(Canvas c, int w, int h, float u) {
        if (stMsg == null || gs.clock > stMsgT) return;
        float a = Math.min(1f, (stMsgT - gs.clock) * 2f);
        tpMeasure.setTextSize(u * 0.026f);
        float tw = tpMeasure.measureText(stMsg) * 0.5f + u * 0.04f;
        rf.set(w * 0.5f - tw, h * 0.47f, w * 0.5f + tw, h * 0.56f);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb((int) (230 * a), 10, 14, 24));
        c.drawRoundRect(rf, u * 0.02f, u * 0.02f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u * 0.003f); p.setColor(Color.argb((int) (255 * a), 255, 196, 54));
        c.drawRoundRect(rf, u * 0.02f, u * 0.02f, p); p.setStyle(Paint.Style.FILL);
        ui.text(c, stMsg, w * 0.5f, h * 0.527f, u * 0.026f, Color.argb((int) (255 * a), 255, 255, 255), Paint.Align.CENTER, false);
    }

    private void storeMsg(String s) { stMsg = s; stMsgT = gs.clock + 2.2f; }

    private RectF[] storeButtons() {
        java.util.ArrayList<RectF> b = new java.util.ArrayList<RectF>(40);
        b.add(rStBack); b.add(rStClaim); b.add(rStAction); b.add(rStUnequip); b.add(rStPrev); b.add(rStNext); b.add(rStRoyale);
        for (RectF r : rStTabs) b.add(r);
        for (RectF r : rStRar) b.add(r);
        for (RectF r : rStWpn) b.add(r);
        for (RectF r : rStCards) b.add(r);
        return b.toArray(new RectF[0]);
    }

    private void onStoreButton(RectF b) {
        Store st = gs.store;
        if (b == rStBack) { storeOpen = false; back(); return; }
        if (b == rStClaim) {
            if (st.claimDaily()) { storeMsg("+" + Store.DAILY_GEMS + " FREE GEMS COLLECTED!"); if (gs.sound != null) { gs.sound.playCoin(); gs.sound.playBell(1.3f); } }
            return;
        }
        if (b == rStRoyale) { royaleOpen = true; royaleTarget = -1; if (gs.sound != null) gs.sound.uiOpen(); return; }
        for (int i = 0; i < 8; i++) if (b == rStTabs[i]) { if (stTab != i) { stTab = i; stPage = 0; stRarity = -1; stWeapon = -1; stSel = null; } if (gs.sound != null) gs.sound.uiSwitch(); return; }
        for (int i = 0; i < 6; i++) if (b == rStRar[i]) { stRarity = i - 1; stPage = 0; stSel = null; click(); return; }
        for (int i = 0; i < 6; i++) if (b == rStWpn[i]) { stWeapon = i - 1; stPage = 0; stSel = null; click(); return; }
        if (b == rStPrev) { if (stPage > 0) { stPage--; click(); } return; }
        if (b == rStNext) { if ((stPage + 1) * 8 < stList.size()) { stPage++; click(); } return; }
        for (int k = 0; k < 8; k++) if (b == rStCards[k]) {
            int idx = stPage * 8 + k;
            if (idx < stList.size()) { stSel = stList.get(idx); if (gs.sound != null) gs.sound.uiSwitch(); }
            return;
        }
        if (b == rStUnequip && stSel != null && stSel.cat == Store.CAT_WSKIN) { st.unequipWeaponSkin(stSel.a); click(); return; }
        if (b == rStAction && stSel != null) {
            if (st.owns(stSel)) { if (!st.equipped(stSel)) { st.equip(stSel); storeMsg("EQUIPPED " + stSel.name); confirm(); } return; }
            int r = st.buy(stSel);
            if (r == 2) { storeMsg("NOT ENOUGH GEMS \u2022 PLAY MATCHES TO EARN MORE"); if (gs.sound != null) gs.sound.uiBack(); }
            else if (r == 0) { storeMsg("UNLOCKED " + stSel.name + "!"); confirm(); if (gs.sound != null) { gs.sound.playCoin(); gs.sound.playBell(1.2f); } }
        }
    }

    private void drawGoldRoyale(Canvas c, int w, int h) {
        float u = Math.min(w, h);
        c.drawColor(Color.argb(205, 4, 5, 10));
        float now = (System.nanoTime() - royaleStartNs) / 1e9f;
        boolean spinning = royaleTarget >= 0 && now < ROYALE_SPIN_S;
        ui.text(c, "GX ROYALE", w * 0.5f, h * 0.11f, u * 0.06f, UiKit.GOLD, Paint.Align.CENTER, false);
        ui.text(c, "LUCKY DRAW \u2022 PREMIUM PARACHUTES & GEMS", w * 0.5f, h * 0.16f, u * 0.022f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        drawGemBalance(c, w * 0.97f, h * 0.09f, u * 0.03f, gs.gold);//
        // prize ring
        float rcx = w * 0.36f, rcy = h * 0.52f, R = h * 0.25f;
        int n = GameState.ROYALE_PRIZES.length;
        int hl;
        if (spinning) {
            // ease-out over several laps, landing on the target
            float k = now / ROYALE_SPIN_S;
            float eased = 1f - (float) Math.pow(1f - k, 3);
            float total = 4 * n + royaleTarget;
            hl = ((int) (eased * total)) % n;
        } else hl = royaleTarget;
        for (int i = 0; i < n; i++) {
            float a = (float) (-Math.PI / 2 + i * 2 * Math.PI / n);
            float x = rcx + (float) Math.cos(a) * R, y = rcy + (float) Math.sin(a) * R;
            float sz = u * 0.085f * (i == hl ? 1.18f : 1f);
            rf2.set(x - sz, y - sz, x + sz, y + sz);
            int[] pz = GameState.ROYALE_PRIZES[i];
            boolean owned = pz[0] == 0 && (gs.ownedSkins & (1 << pz[1])) != 0;
            ui.panel(c, rf2, u * 0.012f, i == hl ? UiKit.GOLD : (pz[0] == 0 ? UiKit.CYAN : 0), i == hl ? 1f : 0.85f);
            if (pz[0] == 0) {
                drawChuteIcon(c, x, y - sz * 0.12f, sz * 0.55f, pz[1]);
                ui.text(c, IslandRenderer.CHUTE_NAMES[pz[1]], x, y + sz * 0.78f, u * 0.0135f, owned ? UiKit.TEXT_DIM : Color.WHITE, Paint.Align.CENTER, false);
            } else {
                p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(255, 196, 40));
                c.drawCircle(x, y - sz * 0.15f, sz * 0.38f, p);
                p.setColor(Color.rgb(200, 130, 10));
                c.drawCircle(x, y - sz * 0.15f, sz * 0.24f, p);
                ui.text(c, "+" + pz[1], x, y + sz * 0.72f, u * 0.024f, Color.WHITE, Paint.Align.CENTER, false);
            }
        }
        // centre: result or spin prompt
        if (royaleTarget >= 0 && !spinning) {
            if (royaleShownResult <= 0f) { royaleShownResult = 1f; if (gs.sound != null) gs.sound.playBell(1.2f); }
            ui.text(c, gs.royaleResult, rcx, rcy, u * 0.021f, UiKit.GOLD, Paint.Align.CENTER, false);
        } else if (!spinning) ui.text(c, "TAP SPIN", rcx, rcy, u * 0.03f, UiKit.TEXT_DIM, Paint.Align.CENTER, false);
        else if (((int) (now * 14f)) != ((int) ((now - 0.016f) * 14f)) && gs.sound != null && now < ROYALE_SPIN_S * 0.8f) gs.sound.uiSwitch();
        // spin button
        rRoyaleSpin.set(rcx - w * 0.11f, h * 0.88f, rcx + w * 0.11f, h * 0.97f);
        ui.goldButton(c, rRoyaleSpin, spinning ? "SPINNING..." : "SPIN", GameState.ROYALE_COST + " GEMS", gs.clock, pressed(rRoyaleSpin));
        // parachute wardrobe
        RectF pan = new RectF(w * 0.64f, h * 0.2f, w * 0.97f, h * 0.86f);
        ui.panel(c, pan, u * 0.02f, UiKit.GOLD, 0.92f);
        ui.text(c, "MY PARACHUTES", pan.left + u * 0.03f, pan.top + u * 0.05f, u * 0.026f, UiKit.GOLD, Paint.Align.LEFT, false);
        float rh = (pan.height() - u * 0.08f) / IslandRenderer.CHUTE_SKINS;
        for (int i = 0; i < IslandRenderer.CHUTE_SKINS; i++) {
            RectF r = rSkinBtn[i];
            r.set(pan.left + u * 0.02f, pan.top + u * 0.07f + i * rh, pan.right - u * 0.02f, pan.top + u * 0.07f + (i + 1) * rh - u * 0.01f);
            boolean own = (gs.ownedSkins & (1 << i)) != 0, eq = gs.chuteSkin == i;
            ui.panel(c, r, u * 0.01f, eq ? UiKit.GOLD : 0, own ? (pressed(r) ? 1f : 0.85f) : 0.45f);
            drawChuteIcon(c, r.left + r.height() * 0.6f, r.centerY(), r.height() * 0.38f, i);
            ui.text(c, IslandRenderer.CHUTE_NAMES[i], r.left + r.height() * 1.25f, r.centerY() - u * 0.002f, u * 0.022f, own ? Color.WHITE : UiKit.TEXT_DIM, Paint.Align.LEFT, false);
            ui.text(c, eq ? "EQUIPPED" : (own ? "TAP TO EQUIP" : "LOCKED"), r.left + r.height() * 1.25f, r.centerY() + u * 0.024f, u * 0.016f,
                    eq ? UiKit.GOLD : (own ? UiKit.CYAN : UiKit.TEXT_DIM), Paint.Align.LEFT, false);
        }
        rRoyaleBack.set(w * 0.02f, h * 0.04f, w * 0.13f, h * 0.13f);
        ui.darkButton(c, rRoyaleBack, "BACK", UiKit.TEXT, pressed(rRoyaleBack), false);
    }

    private Bitmap modeArt(int m) {
        if (m == Level.MODE_CLASSIC_BR) return loadBg[0];
        if (m == Level.MODE_CLASH_TDM) return loadBg[1];
        if (m == Level.MODE_SURVIVAL) return loadBg[2];
        return lobbyThumb;
    }

    private String modeSub(int m) {
        switch (m) {
            case Level.MODE_CLASSIC_BR: return "BHARAT \u2022 2x2 km India \u2022 100 players";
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
        drawV7Hud(c, w, h, u);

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
        // v8: street-food stall signs + monument names floating in the world
        for (int i = 0; i < gs.foodStalls.size(); i++) {
            GameState.FoodStall fs = gs.foodStalls.get(i);
            float dx = fs.x - gs.posX, dz = fs.z - gs.posZ;
            float d = (float) Math.sqrt(dx * dx + dz * dz);
            if (d > 70f || gs.airPhase != GameState.AIR_NONE) continue;
            if (!project(fs.x, fs.y + 3.4f, fs.z, w, h)) continue;
            float a = d < 45f ? 1f : (70f - d) / 25f;
            int al = (int) (255 * a);
            float ts = u * (d < 20f ? 0.026f : 0.021f);
            p.setStyle(Paint.Style.FILL);
            tp.setTextSize(ts);
            float tw = tp.measureText(fs.food) * 0.5f + u * 0.02f;
            rf.set(projX - tw, projY - ts * 1.25f, projX + tw, projY + ts * 1.25f);
            p.setColor(Color.argb((int) (al * 0.78f), 120, 30, 4));
            c.drawRoundRect(rf, u * 0.01f, u * 0.01f, p);
            p.setColor(Color.argb(al, 255, 150, 30));
            c.drawRect(rf.left, rf.bottom - u * 0.004f, rf.right, rf.bottom, p);
            ui.text(c, fs.food, projX, projY + ts * 0.15f, ts, Color.argb(al, 255, 236, 200), Paint.Align.CENTER, false);
            ui.text(c, fs.city.toUpperCase() + " \u2022 " + GameState.BUFF_NAME[fs.buff] + " \u2022 " + Math.round(d) + "m",
                    projX, projY + ts * 1.25f + u * 0.022f, u * 0.016f, Color.argb(al, BUFF_COL[fs.buff] >> 16 & 255, BUFF_COL[fs.buff] >> 8 & 255, BUFF_COL[fs.buff] & 255), Paint.Align.CENTER, false);
        }
        if (gs.map.big != null && gs.airPhase == GameState.AIR_NONE) {
            BigMap.Data bd = gs.map.big;
            for (int i = 0; i < bd.monuments.size(); i++) {
                float[] mo = bd.monuments.get(i);
                float dx = mo[1] - gs.posX, dz = mo[2] - gs.posZ;
                float d = (float) Math.sqrt(dx * dx + dz * dz);
                if (d < 25f || d > 420f) continue;
                if (!project(mo[1], gs.map.terrain != null ? gs.map.terrain.height(mo[1], mo[2]) + 34f : 34f, mo[2], w, h)) continue;
                int al = d > 340f ? (int) (230 * (420f - d) / 80f) : 230;
                ui.text(c, bd.monumentNames.get(i), projX, projY, u * 0.021f, Color.argb(al, 255, 214, 120), Paint.Align.CENTER, false);
                ui.text(c, Math.round(d) + "m", projX, projY + u * 0.026f, u * 0.016f, Color.argb(al, 230, 230, 230), Paint.Align.CENTER, false);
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
        float view = big ? (gs.airPhase != GameState.AIR_NONE ? Math.min(1400f, S * 0.6f) : Math.min(420f, S * 0.17f)) : S;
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
            else if (!big || (e.muzzleFlash > 0f && Math.hypot(e.x - gs.posX, e.z - gs.posZ) < 150f)
                    || (gs.scanT > 0f && Math.hypot(e.x - gs.posX, e.z - gs.posZ) < 90f)) {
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
        drawV7Markers(c, ox, oy, scale, u, 1f);
        c.restore();
        // player arrow (always centred on big map)
        float px = ox + gs.posX * scale, pz = oy + gs.posZ * scale;
        drawPlayerArrow(c, px, pz, u * 0.016f, gs.yaw);
        ui.text(c, "MAP", rf.right - u * 0.008f, rf.bottom - u * 0.008f, u * 0.016f, Color.argb(170, 255, 255, 255), Paint.Align.RIGHT, false);
    }

    private android.graphics.Path railPath;
    private android.graphics.DashPathEffect railDash;
    private float railDashK;

    /** v10.2: the Vande Bharat line (dark rail with sleeper ticks), stations and the live train. */
    private void drawRailway(Canvas c, float ox, float oy, float sc, float u, float k) {
        Railway r = gs.map != null ? gs.map.railway : null;
        if (r == null) return;
        if (railPath == null) railPath = new android.graphics.Path();
        railPath.rewind();
        int n = r.x.length;
        int step = sc > 1.2f ? 1 : (sc > 0.5f ? 2 : 4);
        railPath.moveTo(ox + r.x[0] * sc, oy + r.z[0] * sc);
        for (int i = step; i < n; i += step) railPath.lineTo(ox + r.x[i] * sc, oy + r.z[i] * sc);
        railPath.lineTo(ox + r.x[n - 1] * sc, oy + r.z[n - 1] * sc);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(3f, u * 0.0062f * k));
        p.setColor(Color.argb(235, 40, 36, 34));
        c.drawPath(railPath, p);
        p.setStrokeWidth(Math.max(1.5f, u * 0.0026f * k));
        p.setColor(Color.argb(230, 235, 225, 205));
        if (railDash == null || railDashK != u * k) { railDash = new android.graphics.DashPathEffect(new float[]{u * 0.006f * k, u * 0.004f * k}, 0f); railDashK = u * k; }
        p.setPathEffect(railDash);
        c.drawPath(railPath, p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < r.stations.size(); i++) {
            float[] st = r.stations.get(i);
            float sv = st[1] >= 0f ? (st[1] + st[2]) * 0.5f : st[0];
            int j = Math.max(0, Math.min(n - 1, Math.round(sv / Railway.STEP)));
            float sx = ox + r.x[j] * sc, sy = oy + r.z[j] * sc;
            p.setColor(Color.rgb(30, 30, 34)); c.drawCircle(sx, sy, u * 0.0062f * k, p);
            p.setColor(Color.rgb(255, 200, 40)); c.drawCircle(sx, sy, u * 0.0040f * k, p);
        }
        // the train: thick blue bar from tail to head + white nose
        float[] a = r.car[0], b = r.car[r.car.length - 1];
        float hx = a[0] + (float) Math.sin(a[3]) * a[5], hz = a[2] + (float) Math.cos(a[3]) * a[5];
        float tx = b[0] + (float) Math.sin(b[3]) * b[5], tz = b[2] + (float) Math.cos(b[3]) * b[5];
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(5f, u * 0.0105f * k));
        p.setColor(Color.rgb(250, 250, 250));
        c.drawLine(ox + tx * sc, oy + tz * sc, ox + hx * sc, oy + hz * sc, p);
        p.setStrokeWidth(Math.max(3.5f, u * 0.0075f * k));
        p.setColor(gs.trainWarnFlash > 0f && ((int) (gs.clock * 6f) & 1) == 0 ? Color.rgb(255, 60, 40) : Color.rgb(20, 70, 200));
        for (int i = 0; i < r.car.length; i++) {
            float[] cc = r.car[i];
            float sx = (float) Math.sin(cc[3]) * cc[5] * 0.92f, sz = (float) Math.cos(cc[3]) * cc[5] * 0.92f;
            c.drawLine(ox + (cc[0] - sx) * sc, oy + (cc[2] - sz) * sc, ox + (cc[0] + sx) * sc, oy + (cc[2] + sz) * sc, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawV7Markers(Canvas c, float ox, float oy, float sc, float u, float k) {
        drawRailway(c, ox, oy, sc, u, k);
        if (gs.map != null && !gs.map.ziplines.isEmpty()) {         // v10 ziplines: cyan dashed cable + tower dots
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, u * 0.0032f * k));
            p.setColor(Color.argb(230, 80, 230, 255));
            for (float[] z : gs.map.ziplines) {
                float x0 = ox + z[8] * sc, y0 = oy + z[10] * sc, x1 = ox + z[11] * sc, y1 = oy + z[13] * sc;
                int n = 14;
                for (int i = 0; i < n; i += 2)
                    c.drawLine(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, x0 + (x1 - x0) * (i + 1) / n, y0 + (y1 - y0) * (i + 1) / n, p);
            }
            p.setStyle(Paint.Style.FILL);
            for (float[] z : gs.map.ziplines) {
                c.drawCircle(ox + z[8] * sc, oy + z[10] * sc, u * 0.006f * k, p);
                c.drawCircle(ox + z[11] * sc, oy + z[13] * sc, u * 0.006f * k, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < gs.foodStalls.size(); i++) {            // v8 food stalls: steaming bowl icon
            GameState.FoodStall fs = gs.foodStalls.get(i);
            float x = ox + fs.x * sc, y = oy + fs.z * sc;
            int bc = BUFF_COL[fs.buff];
            p.setColor(fs.cooldown > 0f ? Color.rgb(120, 110, 100) : Color.rgb(255, 120, 20));
            c.drawCircle(x, y, u * 0.0085f * k, p);
            p.setColor(Color.rgb(40, 16, 4));
            c.drawRect(x - u * 0.0055f * k, y - u * 0.0005f * k, x + u * 0.0055f * k, y + u * 0.0035f * k, p);
            p.setColor(bc);
            c.drawCircle(x, y - u * 0.0035f * k, u * 0.0022f * k, p);
        }
        for (int i = 0; i < gs.kiosks.size(); i++) {
            GameState.Kiosk ki = gs.kiosks.get(i);
            float x = ox + ki.x * sc, y = oy + ki.z * sc;
            p.setColor(Color.rgb(255, 196, 40));
            c.drawCircle(x, y, u * 0.0075f * k, p);
            p.setColor(Color.rgb(90, 50, 0));
            c.drawCircle(x, y, u * 0.0035f * k, p);
        }
        if (gs.rakshas != null && gs.rakshas.awakened) {
            float pulse = 1f + 0.3f * (float) Math.sin(gs.clock * 6f);
            for (int i = 0; i < gs.rakshas.mons.size(); i++) {
                Rakshas.Mon m = gs.rakshas.mons.get(i);
                if (!m.alive) continue;
                float x = ox + m.x * sc, y = oy + m.z * sc;
                p.setColor(Color.argb(110, 255, 0, 0));
                c.drawCircle(x, y, u * 0.016f * k * pulse, p);
                p.setColor(Color.rgb(255, 40, 30));
                c.drawCircle(x, y, u * 0.008f * k, p);
                p.setColor(Color.rgb(250, 240, 220));
                c.drawCircle(x - u * 0.0028f * k, y - u * 0.001f * k, u * 0.0016f * k, p);
                c.drawCircle(x + u * 0.0028f * k, y - u * 0.001f * k, u * 0.0016f * k, p);
            }
        }
        for (int i = 0; i < gs.smokes.size(); i++) {
            GameState.SmokeCloud s2 = gs.smokes.get(i);
            p.setColor(Color.argb(110, 230, 230, 230));
            c.drawCircle(ox + s2.x * sc, oy + s2.z * sc, Math.max(u * 0.005f, s2.radius * sc), p);
        }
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
        // v8: active food buff pill (timer bar) above the health bar
        if (gs.buffTimer > 0f && gs.buffType > 0) {
            int bc = BUFF_COL[gs.buffType];
            float pw = bw * 0.62f, ph = u * 0.042f;
            float pxl = (w - pw) * 0.5f, pyt = by - u * 0.075f;
            float pop = gs.buffFlash > 0f ? 1f + 0.12f * (float) Math.sin(gs.buffFlash * 12f) : 1f;
            c.save();
            c.scale(pop, pop, w * 0.5f, pyt + ph * 0.5f);
            rf.set(pxl, pyt, pxl + pw, pyt + ph);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(190, 10, 12, 18));
            c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p);
            float fr = Math.min(1f, gs.buffTimer / GameState.BUFF_DURATION);
            p.setColor(Color.argb(150, Color.red(bc), Color.green(bc), Color.blue(bc)));
            c.drawRoundRect(rf.left, rf.bottom - u * 0.007f, rf.left + pw * fr, rf.bottom, u * 0.003f, u * 0.003f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u * 0.0025f); p.setColor(bc);
            c.drawRoundRect(rf, ph * 0.5f, ph * 0.5f, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(rf.left + ph * 0.5f, rf.centerY(), ph * 0.32f, p);
            ui.text(c, BUFF_TAG[gs.buffType], rf.left + ph * 0.5f, rf.centerY() + u * 0.005f, u * 0.0125f, Color.rgb(15, 15, 20), Paint.Align.CENTER, false);
            ui.text(c, GameState.BUFF_NAME[gs.buffType] + "  " + (int) Math.ceil(gs.buffTimer) + "s", rf.left + ph * 1.1f, rf.centerY() + u * 0.007f, u * 0.019f, Color.WHITE, Paint.Align.LEFT, false);
            c.restore();
        }
        if (gs.drivingVehicle != null) {
            int kmh = Math.round(Math.abs(gs.drivingVehicle.speed) * 3.6f);
            ui.text(c, kmh + " KM/H", w * 0.5f, by - u * 0.03f, u * 0.026f, Color.WHITE, Paint.Align.CENTER, false);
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
            case HudLayout.SKILL: {
                int hh = gs.playerHuman;
                int acc = Color.rgb(Heroes.COL[hh][0], Heroes.COL[hh][1], Heroes.COL[hh][2]);
                boolean ready = gs.skillReady();
                roundBg(c, cx, cy, r, gs.skillT > 0f);
                drawSkillIcon(c, Heroes.SK[hh], cx, cy, r * 0.8f, ready ? acc : Color.rgb(110, 116, 128), false);
                if (!ready) {   // cooldown sweep + seconds
                    float frac = Math.max(0f, Math.min(1f, gs.skillCd / Heroes.CD[hh]));
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(150, 0, 0, 0));
                    rf2.set(cx - r, cy - r, cx + r, cy + r);
                    c.drawArc(rf2, -90f, 360f * frac, true, p);
                    ui.text(c, String.valueOf((int) Math.ceil(gs.skillCd)), cx, cy + r * 0.22f, r * 0.62f, Color.WHITE, Paint.Align.CENTER, false);
                } else {
                    float pulse = 0.5f + 0.5f * (float) Math.sin(gs.clock * 5f);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.1f);
                    p.setColor(Color.argb((int) (120 + 120 * pulse), Color.red(acc), Color.green(acc), Color.blue(acc)));
                    c.drawCircle(cx, cy, r * (1.06f + 0.06f * pulse), p);
                    p.setStyle(Paint.Style.FILL);
                }
                caption(c, Heroes.SKILL[hh], cx, cy, r, u);
                break;
            }
            case HudLayout.GRENADE: {
                roundBg(c, cx, cy, r, active);
                boolean smoke = gs.grenadeMode == 1;
                drawGrenadeIcon(c, cx, cy, r * 0.62f, smoke);
                badge(c, String.valueOf(smoke ? gs.smokeCount : gs.fragCount), cx, cy, r);
                caption(c, smoke ? "SMOKE" : "FRAG", cx, cy, r, u);
                break;
            }
        }
    }

    private void drawTouchControls(Canvas c, int w, int h, float u) {
        for (int i = 0; i < HudLayout.COUNT; i++) rCtl[i].setEmpty();
        rDriveBtn.setEmpty(); rCrateBtn.setEmpty(); rAirBtn.setEmpty(); rZipBtn.setEmpty();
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
            boolean driving = gs.drivingVehicle != null;
            if (driving) rDriveBtn.set(w * 0.66f, h * 0.60f, w * 0.77f, h * 0.69f);   // v10: off-centre so the seated rider stays visible
            else rDriveBtn.set(w * 0.43f, ctxY, w * 0.57f, ctxY + h * 0.1f);
            ui.darkButton(c, rDriveBtn, driving ? "EXIT" : "DRIVE", driving ? UiKit.RED : Color.rgb(60, 230, 130), pressed(rDriveBtn), true);
            ctxY -= h * 0.12f;
        }
        if (gs.zipNear >= 0 && gs.zipLine < 0) {                 // v10 zipline
            rZipBtn.set(w * 0.40f, ctxY, w * 0.60f, ctxY + h * 0.1f);
            ui.goldButton(c, rZipBtn, "ZIPLINE", "TO " + gs.zipDestination(), gs.clock, pressed(rZipBtn));
            ctxY -= h * 0.12f;
        } else if (gs.zipLine >= 0) {
            ui.text(c, "ZIPLINE → " + gs.zipRidingTo() + "   " + Math.round(gs.zipSpeed * 3.6f) + " KM/H",
                    w * 0.5f, h * 0.30f, u * 0.024f, Color.rgb(120, 235, 255), Paint.Align.CENTER, false);
        }
        if (gs.br != null && gs.br.nearestClosedDrop(gs.posX, gs.posZ, 2.6f) != null) {
            rCrateBtn.set(w * 0.41f, ctxY, w * 0.59f, ctxY + h * 0.1f);
            ui.goldButton(c, rCrateBtn, "OPEN CRATE", null, gs.clock, pressed(rCrateBtn));
            ctxY -= h * 0.12f;
        }
        rStashBtn.setEmpty(); rShopBtn.setEmpty(); rNadeSwap.setEmpty();
        if (gs.drivingVehicle == null && gs.nearStash != null && !gs.nearStash.opened) {
            rStashBtn.set(w * 0.40f, ctxY, w * 0.60f, ctxY + h * 0.1f);
            ui.goldButton(c, rStashBtn, "OPEN HIDDEN STASH", gs.nearStash.tier >= 2 ? "LEGENDARY" : (gs.nearStash.tier == 1 ? "RARE" : "COMMON"), gs.clock, pressed(rStashBtn));
            ctxY -= h * 0.12f;
        }
        if (gs.drivingVehicle == null && gs.nearKiosk != null) {
            rShopBtn.set(w * 0.40f, ctxY, w * 0.60f, ctxY + h * 0.1f);
            ui.goldButton(c, rShopBtn, "GX SHOP", gs.coins + " GEMS", gs.clock, pressed(rShopBtn));
            ctxY -= h * 0.12f;
        }
        rEatBtn.setEmpty();
        if (gs.drivingVehicle == null && gs.nearStall != null) {
            GameState.FoodStall fs = gs.nearStall;
            rEatBtn.set(w * 0.37f, ctxY, w * 0.63f, ctxY + h * 0.1f);
            String sub = fs.cooldown > 0f ? "COOKING... " + (int) Math.ceil(fs.cooldown) + "s"
                    : "+" + fs.hp + " HP  \u2022  " + GameState.BUFF_NAME[fs.buff];
            ui.goldButton(c, rEatBtn, "EAT " + fs.food, sub, gs.clock, pressed(rEatBtn));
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
                case HudLayout.GRENADE: active = false; break;
                case HudLayout.SKILL: active = gs.skillT > 0f; break;
            }
            drawControl(c, i, cx, cy, r, active, u);
            rCtl[i].set(cx - r, cy - r, cx + r, cy + r);
        }
        // v7 grenade swap pill (frag <-> smoke)
        if (!rCtl[HudLayout.GRENADE].isEmpty()) {
            RectF g = rCtl[HudLayout.GRENADE];
            float sr = g.width() * 0.26f, sx = g.left - sr * 0.4f, sy = g.top - sr * 0.1f;
            rNadeSwap.set(sx - sr * 1.3f, sy - sr * 1.3f, sx + sr * 1.3f, sy + sr * 1.3f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(200, 14, 20, 30));
            c.drawCircle(sx, sy, sr, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u * 0.003f); p.setColor(UiKit.GOLD);
            c.drawCircle(sx, sy, sr, p);
            ui.text(c, "\u21C4", sx, sy + sr * 0.38f, sr * 1.1f, UiKit.GOLD, Paint.Align.CENTER, false);
        }
    }

    private void drawGrenadeIcon(Canvas c, float cx, float cy, float s, boolean smoke) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(smoke ? Color.rgb(200, 205, 212) : Color.rgb(96, 120, 60));
        rf2.set(cx - s * 0.62f, cy - s * 0.55f, cx + s * 0.62f, cy + s * 0.85f);
        c.drawOval(rf2, p);
        p.setColor(Color.rgb(150, 150, 150));
        c.drawRect(cx - s * 0.26f, cy - s * 0.85f, cx + s * 0.26f, cy - s * 0.5f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(s * 0.14f); p.setColor(Color.rgb(220, 190, 80));
        c.drawLine(cx + s * 0.2f, cy - s * 0.8f, cx + s * 0.7f, cy - s * 0.25f, p);
        c.drawCircle(cx - s * 0.45f, cy - s * 0.85f, s * 0.18f, p);
        if (!smoke) {
            p.setColor(Color.argb(140, 30, 40, 20)); p.setStrokeWidth(s * 0.06f);
            for (int k = -1; k <= 1; k++) c.drawLine(cx - s * 0.55f, cy + k * s * 0.3f + s * 0.15f, cx + s * 0.55f, cy + k * s * 0.3f + s * 0.15f, p);
        } else {
            p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(60, 70, 90));
            c.drawRect(cx - s * 0.6f, cy + s * 0.05f, cx + s * 0.6f, cy + s * 0.3f, p);
        }
    }

    // ================================================================ v7 HUD: coins, rakshas, smoke, shop
    private void drawV7Hud(Canvas c, int w, int h, float u) {
        // inside smoke: whiteout
        for (int i = 0; i < gs.smokes.size(); i++) {
            GameState.SmokeCloud sc = gs.smokes.get(i);
            float d = (float) Math.hypot(sc.x - gs.posX, sc.z - gs.posZ);
            float R = sc.radius * Math.min(1f, (sc.maxLife - sc.life) / 2.5f);
            if (d < R && Math.abs(gs.posY - sc.y) < 6f) {
                float k = Math.min(1f, (R - d) / 2.5f) * Math.min(1f, sc.life / 3f);
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb((int) (215 * k), 222, 224, 228));
                c.drawRect(0, 0, w, h, p);
                break;
            }
        }
        // coin counter (under minimap)
        float cx = rMinimap.left, cy = rMinimap.bottom + u * 0.105f;
        float pop = 1f + Math.min(1f, gs.coinFlash) * 0.25f;
        rf.set(cx, cy - u * 0.032f, cx + u * 0.19f, cy + u * 0.012f);
        ui.panel(c, rf, u * 0.01f, UiKit.CYAN, 0.85f);
        drawGem(c, cx + u * 0.022f, cy - u * 0.01f, u * 0.02f * pop, gemTier(gs.coins / 4));
        ui.text(c, String.valueOf(gs.coins), cx + u * 0.045f, cy - u * 0.0f, u * 0.026f * pop, gs.coinFlash > 0f ? Color.rgb(160, 236, 255) : Color.WHITE, Paint.Align.LEFT, false);
        ui.text(c, "GEMS", rf.right - u * 0.008f, cy - u * 0.002f, u * 0.014f, UiKit.TEXT_DIM, Paint.Align.RIGHT, false);

        // vehicle info
        if (gs.drivingVehicle != null) {
            GameState.Vehicle v = gs.drivingVehicle;
            int t = VehicleTypes.clampType(v.type);
            ui.text(c, VehicleTypes.NAME[t], w * 0.5f, h * 0.935f - u * 0.1f, u * 0.024f, UiKit.GOLD, Paint.Align.CENTER, false);
            float hpf = Math.max(0f, v.hp / v.maxHp);
            rf.set(w * 0.43f, h * 0.935f - u * 0.088f, w * 0.57f, h * 0.935f - u * 0.078f);
            ui.bar(c, rf, hpf, hpf > 0.3f ? Color.rgb(80, 220, 120) : UiKit.RED, Color.argb(150, 30, 30, 30));
            if (VehicleTypes.hasCannon(t)) {
                String st = v.cannonCd > 0f ? "CANNON " + String.format(java.util.Locale.US, "%.1f", v.cannonCd) + "s" : "CANNON READY \u2022 FIRE";
                ui.text(c, st, w * 0.5f, h * 0.935f - u * 0.125f, u * 0.022f, v.cannonCd > 0f ? UiKit.TEXT_DIM : UiKit.RED, Paint.Align.CENTER, false);
            }
        }

        // Rakshas: awaken banner + boss bar
        Rakshas rk = gs.rakshas;
        if (rk != null) {
            if (rk.warnT > 0f) {
                float a = Math.min(1f, rk.warnT);
                float pulse = 0.75f + 0.25f * (float) Math.sin(gs.clock * 12f);
                rf.set(0, h * 0.30f, w, h * 0.42f);
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(0, 0, w, 0, new int[]{Color.argb(0, 0, 0, 0), Color.argb((int) (200 * a), 90, 0, 0), Color.argb(0, 0, 0, 0)}, null, Shader.TileMode.CLAMP));
                c.drawRect(rf, p);
                p.setShader(null);
                ui.text(c, "\u26A0 RAKSHAS HAVE AWAKENED \u26A0", w * 0.5f, h * 0.37f, u * 0.05f * pulse + u * 0.01f, Color.argb((int) (255 * a), 255, 70, 50), Paint.Align.CENTER, false);
                ui.text(c, "TWO DEMONS ROAM BHARAT \u2022 KILL ONE FOR +250 GEMS", w * 0.5f, h * 0.405f, u * 0.022f, Color.argb((int) (230 * a), 255, 220, 200), Paint.Align.CENTER, false);
            }
            Rakshas.Mon best = null; float bd = 1e9f;
            for (int i = 0; i < rk.mons.size(); i++) {
                Rakshas.Mon m = rk.mons.get(i);
                if (!m.alive) continue;
                float d = (float) Math.hypot(m.x - gs.posX, m.z - gs.posZ);
                if (d < bd) { bd = d; best = m; }
            }
            if (best != null && bd < 90f) {
                float bw = w * 0.36f;
                rf.set(w * 0.5f - bw * 0.5f, h * 0.115f, w * 0.5f + bw * 0.5f, h * 0.135f);
                ui.panel(c, new RectF(rf.left - u * 0.006f, rf.top - u * 0.03f, rf.right + u * 0.006f, rf.bottom + u * 0.006f), u * 0.008f, UiKit.RED, 0.85f);
                ui.bar(c, rf, Math.max(0f, best.hp / best.maxHp), Color.rgb(220, 30, 30), Color.argb(170, 40, 10, 10));
                ui.text(c, Rakshas.NAMES[best.id % Rakshas.NAMES.length] + "  \u2022  " + Math.round(bd) + "m", w * 0.5f, rf.top - u * 0.008f, u * 0.02f, Color.rgb(255, 200, 190), Paint.Align.CENTER, false);
            }
        }
        if (gs.shopMsgT > 0f && !gs.shopOpen && gs.shopMsg.length() > 0)
            ui.text(c, gs.shopMsg, w * 0.5f, h * 0.53f, u * 0.026f, UiKit.GOLD, Paint.Align.CENTER, false);
        if (gs.shopOpen) drawShop(c, w, h, u);
    }

    private void drawShop(Canvas c, int w, int h, float u) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(170, 0, 0, 0));
        c.drawRect(0, 0, w, h, p);
        RectF pan = new RectF(w * 0.12f, h * 0.08f, w * 0.88f, h * 0.94f);
        ui.panel(c, pan, u * 0.02f, UiKit.GOLD, 0.97f);
        ui.text(c, "GX SHOP TERMINAL", pan.left + u * 0.04f, pan.top + u * 0.065f, u * 0.042f, UiKit.GOLD, Paint.Align.LEFT, false);
        ui.text(c, "\u25C6 " + gs.coins + " GEMS", pan.right - u * 0.11f, pan.top + u * 0.062f, u * 0.034f, Color.rgb(255, 214, 80), Paint.Align.RIGHT, false);
        rShopClose.set(pan.right - u * 0.095f, pan.top + u * 0.015f, pan.right - u * 0.02f, pan.top + u * 0.09f);
        ui.darkButton(c, rShopClose, "X", UiKit.RED, pressed(rShopClose), false);
        int cols = 4, n = rShopItem.length, rows = (n + cols - 1) / cols;
        float gx0 = pan.left + u * 0.03f, gy0 = pan.top + u * 0.11f;
        float gw = (pan.width() - u * 0.06f), gh = pan.bottom - u * (gs.shopMsgT > 0f ? 0.07f : 0.03f) - gy0;
        float cw = gw / cols, ch = gh / rows, pad = u * 0.008f;
        for (int i = 0; i < n; i++) {
            int col = i % cols, row = i / cols;
            RectF r = rShopItem[i];
            r.set(gx0 + col * cw + pad, gy0 + row * ch + pad, gx0 + (col + 1) * cw - pad, gy0 + (row + 1) * ch - pad);
            int price = GameState.SHOP_PRICE[i];
            boolean afford = gs.coins >= price;
            int kind = GameState.SHOP_KIND[i];
            int accent = kind == 0 || kind == 1 ? UiKit.CYAN : (kind == 8 ? Color.rgb(255, 140, 40) : (kind == 9 ? UiKit.RED : Color.rgb(120, 230, 140)));
            ui.panel(c, r, u * 0.01f, afford ? accent : Color.rgb(80, 80, 80), pressed(r) ? 1f : 0.88f);
            ui.text(c, GameState.SHOP_NAMES[i], r.centerX(), r.top + r.height() * 0.45f, u * 0.0215f, afford ? Color.WHITE : UiKit.TEXT_DIM, Paint.Align.CENTER, false);
            ui.text(c, "\u25CF " + price, r.centerX(), r.top + r.height() * 0.82f, u * 0.026f, afford ? Color.rgb(255, 214, 80) : Color.rgb(140, 110, 60), Paint.Align.CENTER, false);
        }
        if (gs.shopMsgT > 0f && gs.shopMsg.length() > 0)
            ui.text(c, gs.shopMsg, w * 0.5f, pan.bottom - u * 0.025f, u * 0.026f, UiKit.GOLD, Paint.Align.CENTER, false);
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
            BigMap.Data bd = gs.map.big;
            // v8: India map lettering (BHARAT, seas, regions)
            for (int i = 0; i < bd.labels.size(); i++) {
                BigMap.Label lb = bd.labels.get(i);
                float lx = ox + lb.x * sc, ly = oy + lb.z * sc;
                if (lb.size >= 3) {
                    ui.spaced(c, lb.text, lx, ly, u * 0.052f, u * 0.024f, Color.argb(105, 255, 153, 51));
                    ui.spaced(c, "INDIA", lx, ly + u * 0.03f, u * 0.02f, u * 0.014f, Color.argb(120, 255, 255, 255));
                } else if (lb.size == 2) {
                    ui.spaced(c, lb.text, lx, ly, u * 0.024f, u * 0.008f, Color.argb(200, 150, 205, 255));
                } else {
                    ui.spaced(c, lb.text, lx, ly, u * 0.017f, u * 0.006f, Color.argb(170, 255, 240, 210));
                }
            }
            for (int i = 0; i < bd.pois.size(); i++) {
                BigMap.Poi poi = bd.pois.get(i);
                if (poi.name == null) continue;
                float px = ox + poi.x * sc, py = oy + poi.z * sc;
                ui.text(c, poi.name.toUpperCase(), px, py - u * 0.012f, u * 0.0175f, Color.WHITE, Paint.Align.CENTER, false);
                if (poi.food != null && poi.food.length() > 0)
                    ui.text(c, poi.food, px, py + u * 0.022f, u * 0.0118f, Color.argb(215, 255, 178, 90), Paint.Align.CENTER, false);
            }
            // legend
            float lx = rf.right + u * 0.02f, ly = rf.top + u * 0.05f;
            ui.text(c, "BHARAT \u2022 2 x 2 KM", lx, ly, u * 0.026f, UiKit.GOLD, Paint.Align.LEFT, false);
            ui.text(c, bd.pois.size() + " CITIES \u2022 " + gs.foodStalls.size() + " FOOD STALLS", lx, ly + u * 0.035f, u * 0.017f, UiKit.TEXT, Paint.Align.LEFT, false);
            ui.text(c, "EAT LOCAL FOOD FOR:", lx, ly + u * 0.08f, u * 0.018f, Color.rgb(255, 178, 90), Paint.Align.LEFT, false);
            for (int b = 1; b <= 4; b++) {
                float yy = ly + u * 0.08f + b * u * 0.034f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(BUFF_COL[b]);
                c.drawCircle(lx + u * 0.008f, yy - u * 0.006f, u * 0.007f, p);
                ui.text(c, GameState.BUFF_NAME[b], lx + u * 0.024f, yy, u * 0.016f, Color.WHITE, Paint.Align.LEFT, false);
                ui.text(c, GameState.BUFF_DESC[b], lx + u * 0.024f, yy + u * 0.017f, u * 0.012f, UiKit.TEXT_DIM, Paint.Align.LEFT, false);
            }
            if (gs.foodsEaten > 0)
                ui.text(c, "DISHES EATEN: " + gs.foodsEaten, lx, ly + u * 0.3f, u * 0.017f, UiKit.GOLD, Paint.Align.LEFT, false);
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
        drawV7Markers(c, ox, oy, sc, u, 1.3f);
        if (gs.map.landmarkNames != null)
            for (int i = 0; i < gs.map.landmarkNames.size() && i < gs.map.landmarks.size(); i++) {
                float[] lm = gs.map.landmarks.get(i);
                float lmx = ox + lm[0] * sc, lmy = oy + lm[1] * sc;
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.rgb(255, 210, 90));
                path.reset(); path.moveTo(lmx, lmy - u * 0.009f); path.lineTo(lmx + u * 0.007f, lmy + u * 0.005f); path.lineTo(lmx - u * 0.007f, lmy + u * 0.005f); path.close();
                c.drawPath(path, p);
                ui.text(c, gs.map.landmarkNames.get(i), lmx, lmy - u * 0.014f, u * 0.0145f, Color.rgb(255, 214, 120), Paint.Align.CENTER, false);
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
        if (gs.lastGoldAward > 0) {
            float k = Math.max(0f, Math.min(1f, endT() * 2f - 1.6f));
            ui.text(c, "+" + gs.lastGoldAward + " GEMS ADDED TO WALLET  \u2022  " + gs.coinsEarnedTotal + " GEMS LOOTED  \u2022  SPEND THEM IN THE GX STORE", w * 0.5f, h * 0.69f, u * 0.026f,
                    Color.argb((int) (255 * k), 255, 205, 60), Paint.Align.CENTER, false);
        }
        if (gs.score >= gs.highScore && gs.score > 0) ui.text(c, "NEW BEST SCORE!", w * 0.5f, h * 0.73f, u * 0.024f, UiKit.GOLD, Paint.Align.CENTER, false);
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
        try {
            return touchImpl(ev);
        } catch (RuntimeException ex) {
            CrashGuard.recovered("touch", ex);
            return true;
        }
    }

    private boolean touchImpl(MotionEvent ev) {
        int action = ev.getActionMasked();
        int idx = ev.getActionIndex();
        int pid = ev.getPointerId(idx);
        float x = ev.getX(idx), y = ev.getY(idx);
        boolean down = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN;
        boolean up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL;

        uiWaiting.incrementAndGet();
        synchronized (gs) {
            uiWaiting.decrementAndGet();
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
            if (sc == GameState.SCREEN_LOBBY && !modePicker && !royaleOpen && !storeOpen && downRect == null && x > w * 0.3f && x < w * 0.68f) {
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
                if (heroOpen) {
                    RectF[] b = new RectF[Heroes.COUNT + 2 + rTone.length];
                    b[0] = rHeroBack; b[1] = rHeroAction;
                    System.arraycopy(rHeroTiles, 0, b, 2, Heroes.COUNT);
                    System.arraycopy(rTone, 0, b, 2 + Heroes.COUNT, rTone.length);
                    return b;
                }
                if (royaleOpen) return new RectF[]{rRoyaleBack, rRoyaleSpin, rSkinBtn[0], rSkinBtn[1], rSkinBtn[2], rSkinBtn[3], rSkinBtn[4]};
                if (storeOpen) return storeButtons();
                return new RectF[]{rStart, rModeCard, rGoldCard, rHeroCard, rSettings, rSound, rHowTo, rLanTile, rTrainTile, rHudTile, rSetTile,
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
            if (heroOpen) {
                if (b == rHeroBack) { heroOpen = false; gs.heroPreview = -1; back(); return; }
                if (b == rHeroAction) {
                    int sel = gs.heroPreview < 0 ? gs.playerHuman : gs.heroPreview;
                    int r = gs.buyOrSelectHero(sel);
                    if (r < 0) { heroMsg = "NOT ENOUGH GEMS \u2022 WIN MATCHES, KILL RAKSHAS & BOTS"; if (gs.sound != null) gs.sound.uiBack(); }
                    else { heroMsg = (r == 2 ? "UNLOCKED " : "SELECTED ") + Heroes.NAME[sel] + "!"; confirm(); }
                    heroMsgT = gs.clock + 2.5f;
                    return;
                }
                for (int i = 0; i < rTone.length; i++) if (b == rTone[i]) { gs.setComplexion(i); if (gs.sound != null) gs.sound.uiSwitch(); return; }
                for (int i = 0; i < Heroes.COUNT; i++) if (b == rHeroTiles[i]) { gs.heroPreview = i; if (gs.sound != null) gs.sound.uiSwitch(); return; }
                return;
            }
            if (royaleOpen) {
                boolean spinning = royaleTarget >= 0 && (System.nanoTime() - royaleStartNs) / 1e9f < ROYALE_SPIN_S;
                if (b == rRoyaleBack) { if (!spinning) { royaleOpen = false; back(); } return; }
                if (b == rRoyaleSpin && !spinning) {
                    int slot = gs.goldRoyaleSpin();
                    if (slot < 0) { gs.royaleResult = "NOT ENOUGH GEMS \u2022 WIN MATCHES & KILL RAKSHAS"; royaleTarget = -1; if (gs.sound != null) gs.sound.uiBack(); }
                    else { royaleTarget = slot; royaleStartNs = System.nanoTime(); royaleShownResult = 0f; confirm(); }
                    return;
                }
                for (int i = 0; i < rSkinBtn.length; i++) if (b == rSkinBtn[i] && !spinning) { gs.equipChute(i); click(); return; }
                return;
            }
            if (storeOpen) { onStoreButton(b); return; }
            if (b == rHeroCard) { heroOpen = true; gs.heroPreview = gs.playerHuman; if (gs.sound != null) gs.sound.uiOpen(); return; }
            if (b == rGoldCard) { openStore(Store.CAT_FEATURED); return; }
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
                if (gs.shopOpen) {
                    if (rShopClose.contains(x, y)) { gs.setShopOpen(false); click(); return; }
                    for (int i = 0; i < rShopItem.length; i++) if (rShopItem[i].contains(x, y)) { gs.buyItem(i); return; }
                    return;   // modal swallows touches
                }
                if (!rStashBtn.isEmpty() && rStashBtn.contains(x, y)) { gs.openStash(); return; }
                if (!rShopBtn.isEmpty() && rShopBtn.contains(x, y)) { resetPointers(); gs.setShopOpen(true); click(); return; }
                if (!rEatBtn.isEmpty() && rEatBtn.contains(x, y)) { gs.eatFood(); return; }
                if (!rNadeSwap.isEmpty() && rNadeSwap.contains(x, y) && gs.drivingVehicle == null && gs.airPhase == GameState.AIR_NONE) { gs.cycleGrenade(); return; }
                if (rPause.contains(x, y)) { resetPointers(); gs.screen = GameState.SCREEN_PAUSED; click(); return; }
                if (rMinimap.contains(x, y)) { mapOpen = true; if (gs.sound != null) gs.sound.uiOpen(); return; }
                if (rCamMode.contains(x, y)) { gs.toggleCameraMode(); return; }
                if (!rAirBtn.isEmpty() && rAirBtn.contains(x, y)) { gs.jump(); return; }
                if (!rDriveBtn.isEmpty() && rDriveBtn.contains(x, y)) { gs.toggleDrive(); return; }
                if (!rZipBtn.isEmpty() && rZipBtn.contains(x, y)) { gs.useZipline(); return; }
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
                        if (hit(HudLayout.GRENADE, x, y)) { gs.throwGrenade(); return; }
                        if (hit(HudLayout.SKILL, x, y)) { gs.useSkill(); return; }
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
