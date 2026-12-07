package com.godex.gxfps;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import java.util.IdentityHashMap;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

/**
 * GX DeadZone v5.0 - Next-Gen OpenGL ES 3.0 Renderer.
 *
 *  - GPU 4-bone vertex skinning of the 11,376-triangle Mixamo-rigged tactical soldier (22 bones)
 *  - 16 baked 30-FPS motion clips (rifle + pistol sets: idle/walk/run/ADS/crouch/crouch-walk/jump/death)
 *    with per-bone cross-fading, upper-body ADS layering and runtime spine pitch aiming
 *  - Weapons locked to the skeleton's 2-handed IK weapon socket every frame
 *  - 2048x2048 real-time directional sun shadow map with 9-tap hardware PCF
 *  - Per-pixel hemisphere + sun + Blinn specular + rim lighting, linear-space shading, ACES tonemapping
 *  - Procedural sky with sun disk and drifting FBM clouds, animated ocean with fresnel + sun glint,
 *    wind-animated grass blades and swaying palms
 *  - 4x MSAA (when available), trilinear + anisotropic texture filtering
 */
public class GameView extends GLSurfaceView implements GLSurfaceView.Renderer {

    private static final float[] SUN = normalize3(0.45f, 0.82f, 0.35f);
    // Quality tier: emulators / software rasterizers get a light profile, real GPUs get 2048 PCF + 4x MSAA
    private static final boolean LOW_TIER = android.os.Build.HARDWARE.contains("ranchu")
            || android.os.Build.HARDWARE.contains("goldfish") || android.os.Build.FINGERPRINT.contains("generic");
    private static final int SHADOW_SIZE = LOW_TIER ? 1024 : 2048;
    private static final float SHADOW_HALF = 30f;

    // Weapon muzzle points (gun-local y, z) for G18, M1887, MP40, SCAR, AWM
    private static final float[][] MUZZLE = {{0.065f, 0.47f}, {-0.012f, 0.85f}, {0.05f, 0.59f}, {0.05f, 0.78f}, {0.02f, 1.03f}};
    // Bind-pose position of Spine1 (pitch pivot) in character space
    private static final float[] PIVOT_BIND = {0.0008f, 1.2312f, -0.0182f};

    private final GameState gs;
    private final HudView hud;
    private final Context ctx;

    // Programs + uniforms
    private int progStatic, progSkin, progDepthStatic, progDepthSkin, progSky;
    private final int[] uS = new int[28];   // static program uniforms
    private final int[] uK = new int[28];   // skinned program uniforms
    private int uDSAlpha = -1, uDSTex = -1;
    private int uDSLightVP, uDSModel, uDSInst, uDKLightVP, uDKModel, uDKBones;
    private int uSkyInvVP, uSkyCam, uSkySun, uSkyTime;
    static final int U_VP = 0, U_MODEL = 1, U_LIGHTVP = 2, U_TIME = 3, U_MODE = 4, U_TEX = 5, U_SHADOW = 6,
            U_TINT = 7, U_UNLIT = 8, U_CAM = 9, U_SUN = 10, U_SPEC = 11, U_RIM = 12, U_SHADOWON = 13,
            U_TEXEL = 14, U_FOG = 15, U_BONES = 16;
    static final int U_INST = 17, U_DET0 = 18, U_DET1 = 19, U_NRM = 20, U_NRM1 = 21, U_NRMON = 22, U_FOGP = 23;
    static final float[] IDENTITY = new float[16];
    static { Matrix.setIdentityM(IDENTITY, 0); }

    // ---- v6 island renderer + accessors used by IslandRenderer
    private IslandRenderer island;
    private final int[] texExtra = new int[17];
    int texWhiteId() { return texWhite; }
    boolean lowTier() { return LOW_TIER; }
    /** v8.1: device RAM in GB (phones under ~7 GB get the half-res 2048 map texture to avoid memory kills). */
    private float ramGb = -1f;
    float ramGb() {
        if (ramGb < 0f) {
            try {
                android.app.ActivityManager am = (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                ramGb = mi.totalMem / (1024f * 1024f * 1024f);
            } catch (Throwable t) { ramGb = 4f; }
            android.util.Log.i("GXDeadZone", "device RAM " + ramGb + " GB");
        }
        return ramGb;
    }
    int mapSample() { return LOW_TIER || ramGb() < 7f ? 2 : 1; }
    int quality() { return gs.graphicsQuality; }
    // v7 perf: fog computed once per frame; everything past ~97% fog is culled (terrain, proxies)
    private float fogStart = 110f, fogDens = 0.0016f;
    float fogCullDist() { return fogStart + 3.5f / Math.max(1e-5f, fogDens); }
    private void updateFog() {
        float agl = Math.max(0f, camPos[1] - gs.groundY(camPos[0], camPos[2]));
        int q = quality();
        float qk = lowTier() ? 1.9f : (q <= 0 ? 1.8f : (q == 1 ? 1.3f : 1f));
        fogStart = 110f + agl * 0.6f;
        fogDens = 0.0016f * qk / (1f + agl / 90f);
    }
    boolean isShadowPass() { return shadowPass; }
    int progStaticId() { return progStatic; }
    int progDepthStaticId() { return progDepthStatic; }
    int[] staticUniforms() { return uS; }
    int depthInstLoc() { return uDSInst; }
    int depthAlphaLoc() { return uDSAlpha; }
    int depthTexLoc() { return uDSTex; }
    int depthLightVPLoc() { return uDSLightVP; }
    float[] lightVPMat() { return lightVP; }
    int worldTex(int t) { return texIds[t]; }
    void drawStaticPublic(GxAssets.GpuMesh m, int tex, float[] model, float r, float g, float b, float a,
                          float unlit, float spec, float rim, int mode) {
        drawStatic(m, tex, model, r, g, b, a, unlit, spec, rim, mode);
    }
    private boolean bigMap() { return island != null && island.attached(); }
    private int texLobby;
    private GxAssets.GpuMesh lobbyQuad;
    private static boolean isMenu(int sc) {
        return sc == GameState.SCREEN_LOBBY || sc == GameState.SCREEN_HOWTO || sc == GameState.SCREEN_SETTINGS
                || sc == GameState.SCREEN_LAN || sc == GameState.SCREEN_SPLASH || sc == GameState.SCREEN_LOADING;
    }

    // Shadow map
    private int shadowFbo = 0, shadowTex = 0;
    private boolean shadowsOk = false;

    // Textures
    private final int[] texIds = new int[WorldBuilder.NUM_TEX];
    private int texOcean, texWhite;
    private final int[] charTex = new int[4];

    // Assets
    private GxAssets.SkinnedMesh soldier;
    // v9: realistic Blender/MPFB Indian soldier humans (LOD0 ~13k tris, LOD1 ~3.8k tris), all on the soldier rig
    static final String[] HUMAN_IDS = Heroes.ID;   // v10: 20 Blender/MPFB heroes, loaded on demand
    private final GxAssets.SkinnedMesh[] hum = new GxAssets.SkinnedMesh[Heroes.COUNT], humLod = new GxAssets.SkinnedMesh[Heroes.COUNT];
    private final int[] humTex = new int[Heroes.COUNT];
    private final boolean[] humLoaded = new boolean[Heroes.COUNT];
    private boolean humSmallRam = false;
    private android.content.Context humCtx;
    private int drawHuman = -1, humanCounter = 0;
    private boolean drawLod = false;
    private GxAssets.AnimSet anims;
    private final GxAssets.GpuMesh[] guns = new GxAssets.GpuMesh[5];
    private GxAssets.GpuMesh jeep, pickup, wheel, palm, oak, crate;
    private GxAssets.GpuMesh trainNose, trainCoach, trainNoseL, trainCoachL, boomArm, boomLamp;   // v10.2 Vande Bharat
    // v7 Bharat Battle Royale meshes
    private final GxAssets.GpuMesh[] vehMesh = new GxAssets.GpuMesh[VehicleTypes.COUNT];
    private final GxAssets.GpuMesh[] vehGlass = new GxAssets.GpuMesh[VehicleTypes.COUNT];   // v10 Blender glazing (translucent)
    private int poseSeat = -1;            // v10: -1 none, else VehicleTypes.SEAT_POSE of the ridden vehicle
    private float poseSeatPedal = 0f;
    private GxAssets.GpuMesh gorBody, gorArmL, gorArmR, gorLegL, gorLegR, gorEyes;   // v10 Blender gorilla Rakshas
    private GxAssets.GpuMesh cwheel, rakBody, rakClub, stashChest, kioskMesh, grenadeMesh, coinMesh;
    /** v11 Blender GX gem pickups (bronze, silver, gold, diamond) */
    private final GxAssets.GpuMesh[] gemMesh = new GxAssets.GpuMesh[4];
    /** v11 weapon skin used by the next drawSoldier() call (0 = factory) */
    private int drawGunSkin = 0;
    /** v11 complexion index for the next drawSoldier() call (0 = baked default) */
    private int drawTone = 0;
    private int uSkinToneLoc = -1, uBaseYLoc = -1;
    private final GxAssets.GpuMesh[] decoMesh = new GxAssets.GpuMesh[BigMap.DECO_COUNT];
    private static final String[] DECO_FILES = {"hh_crypt", "hh_gravestone", "hh_grave_a", "hh_pumpkin_orange_jackolantern", "hh_post_skull",
            "hh_lantern_standing", "hh_coffin", "hh_arch_gate", "hh_character_ghost", "hh_fence", "hh_fire_basket", null};
    private float soldierScale = 1f, statueR = -1f, statueG, statueB;
    private GxAssets.GpuMesh boulder, barrel, medkit, ammo, glooOrb, glooWall, safeZone, muzzle, cube, ocean;
    private final GxAssets.GpuMesh[] vests = new GxAssets.GpuMesh[4];
    private final GxAssets.GpuMesh[] helmets = new GxAssets.GpuMesh[4];
    private final GxAssets.GpuMesh[] world = new GxAssets.GpuMesh[WorldBuilder.NUM_TEX];
    private GxAssets.GpuMesh horizon, grass;

    // Matrices
    private final float[] projMat = new float[16];
    private final float[] viewMat = new float[16];
    private final float[] vpMat = new float[16];
    private final float[] invVP = new float[16];
    private final float[] lightView = new float[16];
    private final float[] lightProj = new float[16];
    private final float[] lightVP = new float[16];
    private final float[] modelMat = new float[16];
    private final float[] charRoot = new float[16];
    private final float[] tmpMat = new float[16];
    private final float[] tmpMat2 = new float[16];
    private final float[] gunWorld = new float[16];
    private final float[] pitchMat = new float[16];
    private final float[] invView = new float[16];
    private final float[] camPos = new float[3];

    // Pose buffers
    private final float[] poseB = new float[22 * 12];
    private final float[] poseG = new float[16];
    private final float[] sampB = new float[22 * 12];
    private final float[] sampG = new float[16];
    private final float[] accUB = new float[22 * 12];
    private final float[] accUG = new float[16];

    private int vpW = 1280, vpH = 720;
    private float currentFov = 68f;
    private long lastFrameNs = 0L;
    private float prevStepPhase = 0f;
    private final IdentityHashMap<GameState.Enemy, Float> lastEnemyFlash = new IdentityHashMap<GameState.Enemy, Float>();
    private boolean shadowPass = false;

    public GameView(Context ctx, GameState gs, HudView hud) {
        super(ctx);
        this.ctx = ctx;
        this.gs = gs;
        this.hud = hud;
        setEGLContextClientVersion(3);
        setEGLConfigChooser(new MsaaConfigChooser());
        if (LOW_TIER) getHolder().setFixedSize(640, 300);
        else applyRenderScale(gs.graphicsQuality);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    }

    private int appliedQuality = -1;

    /** v7 perf: render the 3D scene at a capped resolution (HUD stays native). Smooth 540p, Balanced 720p, Ultra 900p. */
    public void applyRenderScale(int q) {
        if (LOW_TIER) return;
        appliedQuality = q;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = Math.max(dm.widthPixels, dm.heightPixels), h = Math.min(dm.widthPixels, dm.heightPixels);
        int cap = q <= 0 ? 540 : (q == 1 ? 720 : 900);
        if (h > cap) getHolder().setFixedSize(Math.round(w * cap / (float) h), cap);
        else getHolder().setSizeFromLayout();
    }

    /** Tries 4x MSAA + 24-bit depth, then falls back gracefully. */
    private static class MsaaConfigChooser implements GLSurfaceView.EGLConfigChooser {
        private static final int EGL_OPENGL_ES3_BIT = 0x40;

        @Override
        public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
            int[][] attempts = {
                    LOW_TIER ? new int[]{EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24,
                            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL10.EGL_NONE} :
                    new int[]{EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24,
                            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE},
                    {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24,
                            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL10.EGL_NONE},
                    {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16,
                            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL10.EGL_NONE},
                    {EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_NONE}
            };
            for (int[] attr : attempts) {
                int[] num = new int[1];
                EGLConfig[] cfgs = new EGLConfig[1];
                if (egl.eglChooseConfig(display, attr, cfgs, 1, num) && num[0] > 0 && cfgs[0] != null) {
                    return cfgs[0];
                }
            }
            return null;
        }
    }

    // ================================================================ SURFACE SETUP
    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        GxAssets.detectCaps();
        android.util.Log.i("GXDeadZone", "GL_RENDERER=" + GLES30.glGetString(GLES30.GL_RENDERER)
                + " GL_VERSION=" + GLES30.glGetString(GLES30.GL_VERSION));
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthFunc(GLES30.GL_LEQUAL);
        GLES30.glDisable(GLES30.GL_CULL_FACE);

        progStatic = Shaders.link(Shaders.STATIC_VS, Shaders.LIT_FS);
        progSkin = Shaders.link(Shaders.SKIN_VS, Shaders.LIT_FS);
        progDepthStatic = Shaders.link(Shaders.DEPTH_STATIC_VS, Shaders.DEPTH_ALPHA_FS);
        progDepthSkin = Shaders.link(Shaders.DEPTH_SKIN_VS, Shaders.DEPTH_FS);
        progSky = Shaders.link(Shaders.SKY_VS, Shaders.SKY_FS);
        fetchUniforms(progStatic, uS);
        fetchUniforms(progSkin, uK);
        uSkinToneLoc = GLES30.glGetUniformLocation(progSkin, "uSkinTone");
        uBaseYLoc = GLES30.glGetUniformLocation(progStatic, "uBaseY");
        uDSLightVP = GLES30.glGetUniformLocation(progDepthStatic, "uLightVP");
        uDSModel = GLES30.glGetUniformLocation(progDepthStatic, "uModel");
        uDSInst = GLES30.glGetUniformLocation(progDepthStatic, "uInst");
        uDSAlpha = GLES30.glGetUniformLocation(progDepthStatic, "uAlphaTest");
        uDSTex = GLES30.glGetUniformLocation(progDepthStatic, "uTex");
        uDKLightVP = GLES30.glGetUniformLocation(progDepthSkin, "uLightVP");
        uDKModel = GLES30.glGetUniformLocation(progDepthSkin, "uModel");
        uDKBones = GLES30.glGetUniformLocation(progDepthSkin, "uBones");
        uSkyInvVP = GLES30.glGetUniformLocation(progSky, "uInvVP");
        uSkyCam = GLES30.glGetUniformLocation(progSky, "uCamPos");
        uSkySun = GLES30.glGetUniformLocation(progSky, "uSunDir");
        uSkyTime = GLES30.glGetUniformLocation(progSky, "uTime");

        int[] sf = GxAssets.createShadowFbo(SHADOW_SIZE);
        shadowFbo = sf[0];
        shadowTex = sf[1];
        shadowsOk = shadowFbo != 0;

        // ---- Textures (baked 512..1024px assets; procedural fallback) ----
        texWhite = Textures.makeWhiteTex();
        texIds[0] = texWhite;
        GxAssets.hd = gs.graphicsQuality >= 2 && !LOW_TIER;   // ULTRA: 2K HD texture set
        int[] fallback = {texWhite, Textures.makeStuccoWarmTex(), Textures.makeStuccoBlueTex(), Textures.makeFactorySteelTex(),
                Textures.makeBrickVillaTex(), Textures.makeWoodFloorTex(), Textures.makeConcreteTex(), Textures.makeContainerTex(),
                Textures.makeGlooHexTex(), Textures.makeGrassTex(), Textures.makeAsphaltTex(), Textures.makeRoofTileTex()};
        for (int t = 1; t < WorldBuilder.NUM_TEX; t++) {
            String ext = (t == 8) ? ".png" : ".jpg";
            texIds[t] = GxAssets.loadTexture(ctx, "textures/tex_" + t + ext, fallback[t]);
        }
        texOcean = GxAssets.loadTexture(ctx, "textures/tex_12.jpg", texWhite);
        for (int i = 0; i < 4; i++) {
            charTex[i] = GxAssets.loadTexture(ctx, "textures/char_" + i + ".jpg", texWhite);
        }

        // ---- 3D models ----
        android.content.res.AssetManager am = ctx.getAssets();
        soldier = GxAssets.loadSkinned(am, "models/soldier.gxm");
        humSmallRam = LOW_TIER || ramGb() < 4.6f;
        humCtx = ctx;
        java.util.Arrays.fill(humLoaded, false);
        syncHeroes(99);
        anims = GxAssets.loadAnims(am, "models/soldier_anims.gxa");
        for (int w = 0; w < 5; w++) {
            guns[w] = GxAssets.loadStatic(am, "models/gun_" + w + ".gxm");
            if (guns[w] == null) guns[w] = GxAssets.fromMeshBuilder(MeshBuilder.buildWeapon3P(w));
        }
        {
            String[] gt = {"bronze", "silver", "gold", "diamond"};
            for (int k = 0; k < 4; k++) gemMesh[k] = GxAssets.loadStatic(am, "models/gem_pickup_" + gt[k] + ".gxm");
        }
        jeep = GxAssets.loadStatic(am, "models/veh_jeep.gxm");
        pickup = GxAssets.loadStatic(am, "models/veh_pickup.gxm");
        wheel = GxAssets.loadStatic(am, "models/veh_wheel.gxm");
        palm = GxAssets.loadStatic(am, "models/prop_palm.gxm");
        oak = GxAssets.loadStatic(am, "models/prop_tree.gxm");
        crate = GxAssets.loadStatic(am, "models/prop_crate.gxm");
        if (jeep == null) jeep = GxAssets.fromMeshBuilder(MeshBuilder.buildJeepBody());
        if (pickup == null) pickup = GxAssets.fromMeshBuilder(MeshBuilder.buildPickupBody());
        if (wheel == null) wheel = GxAssets.fromMeshBuilder(MeshBuilder.buildVehicleWheel());
        if (palm == null) palm = GxAssets.fromMeshBuilder(MeshBuilder.buildTreeMesh());
        if (oak == null) oak = palm;
        if (crate == null) crate = GxAssets.fromMeshBuilder(MeshBuilder.buildSupplyCrateMesh());
        for (int t = 0; t < VehicleTypes.COUNT; t++) {
            vehMesh[t] = t == 0 ? jeep : (t == 1 ? pickup : GxAssets.loadStatic(am, "models/" + VehicleTypes.MESH[t] + ".gxm"));
            if (vehMesh[t] == null) vehMesh[t] = jeep;
            vehGlass[t] = GxAssets.loadStatic(am, "models/" + VehicleTypes.MESH[t] + "_glass.gxm");
        }
        cwheel = GxAssets.loadStatic(am, "models/veh_cwheel.gxm");
        // v10.2: Blender-built Vande Bharat (tools/blender/gen_train.py) + level-crossing boom arm
        trainNose = GxAssets.loadStatic(am, "models/train_nose.gxm");
        trainCoach = GxAssets.loadStatic(am, "models/train_coach.gxm");
        trainNoseL = GxAssets.loadStatic(am, "models/train_nose_lod1.gxm");
        trainCoachL = GxAssets.loadStatic(am, "models/train_coach_lod1.gxm");
        if (trainNoseL == null) trainNoseL = trainNose;
        if (trainCoachL == null) trainCoachL = trainCoach;
        {
            MeshBuilder bm = new MeshBuilder();
            for (int k = 0; k < 8; k++) {
                boolean red = (k & 1) == 0;
                bm.addBox((k + 0.5f) / 8f, 0f, 0f, 1f / 8f, 0.11f, 0.08f, red ? 0.86f : 0.96f, red ? 0.10f : 0.96f, red ? 0.08f : 0.94f);
            }
            boomArm = GxAssets.fromMeshBuilder(bm.build());
            MeshBuilder lm = new MeshBuilder();
            lm.addBox(0f, 0f, 0f, 0.26f, 0.26f, 0.12f, 1f, 1f, 1f);
            boomLamp = GxAssets.fromMeshBuilder(lm.build());
        }
        if (cwheel == null) cwheel = wheel;
        rakBody = GxAssets.loadStatic(am, "models/rakshas_body.gxm");
        gorBody = GxAssets.loadStatic(am, "models/rak_g_body.gxm");
        gorArmL = GxAssets.loadStatic(am, "models/rak_g_armL.gxm");
        gorArmR = GxAssets.loadStatic(am, "models/rak_g_armR.gxm");
        gorLegL = GxAssets.loadStatic(am, "models/rak_g_legL.gxm");
        gorLegR = GxAssets.loadStatic(am, "models/rak_g_legR.gxm");
        gorEyes = GxAssets.loadStatic(am, "models/rak_g_eyes.gxm");
        rakClub = GxAssets.loadStatic(am, "models/rakshas_club.gxm");
        stashChest = GxAssets.loadStatic(am, "models/stash_chest.gxm");
        kioskMesh = GxAssets.loadStatic(am, "models/shop_kiosk.gxm");
        for (int i = 0; i < DECO_FILES.length; i++) if (DECO_FILES[i] != null) decoMesh[i] = GxAssets.loadStatic(am, "models/" + DECO_FILES[i] + ".gxm");
        // v8 BHARAT: procedural Indian monuments + food stall
        for (int i = LandmarkMeshes.FIRST; i <= LandmarkMeshes.LAST && i < decoMesh.length; i++)
            if (i != LandmarkMeshes.PALM) decoMesh[i] = GxAssets.fromMeshBuilder(LandmarkMeshes.build(i));
        decoMesh[BigMap.DECO_ZIPTOWER] = GxAssets.loadStatic(am, "models/zip_tower.gxm");   // v10 Blender zipline tower
        zipCable = null; zipCableMap = null;
        {
            MeshBuilder gb = new MeshBuilder();
            gb.addEllipsoid(0f, 0f, 0f, 0.075f, 0.095f, 0.075f, 8, 10, 0.24f, 0.30f, 0.16f);
            gb.addCylinderY(0f, 0.08f, 0f, 0.03f, 0.03f, 0.05f, 8, 0.55f, 0.55f, 0.55f);
            gb.addCylinderY(0.035f, 0.07f, 0f, 0.008f, 0.008f, 0.06f, 5, 0.75f, 0.68f, 0.30f);
            grenadeMesh = GxAssets.fromMeshBuilder(gb.build());
        }
        {
            // v7 ground coin pile: thick gold disc + rim + a second tilted coin
            MeshBuilder cb = new MeshBuilder();
            cb.addCylinderZ(0f, 0.20f, -0.025f, 0.17f, 0.05f, 20, 1.0f, 0.78f, 0.18f);
            cb.addCylinderZ(0f, 0.20f, -0.032f, 0.12f, 0.064f, 18, 0.86f, 0.58f, 0.08f);
            cb.addCylinderY(0.10f, 0.0f, 0.06f, 0.12f, 0.12f, 0.035f, 16, 0.95f, 0.70f, 0.14f);
            cb.addCylinderY(-0.08f, 0.0f, -0.05f, 0.11f, 0.11f, 0.035f, 16, 1.0f, 0.80f, 0.20f);
            coinMesh = GxAssets.fromMeshBuilder(cb.build());
        }

        boulder = GxAssets.fromMeshBuilder(MeshBuilder.buildBoulderMesh());
        barrel = GxAssets.fromMeshBuilder(MeshBuilder.buildBarrelMesh());
        medkit = GxAssets.fromMeshBuilder(MeshBuilder.buildMedkitPickup());
        ammo = GxAssets.fromMeshBuilder(MeshBuilder.buildAmmoPickup());
        glooOrb = GxAssets.fromMeshBuilder(MeshBuilder.buildGlooOrbPickup());
        glooWall = GxAssets.fromMeshBuilder(MeshBuilder.buildGlooWall());
        safeZone = GxAssets.fromMeshBuilder(MeshBuilder.buildSafeZoneCylinder());
        muzzle = GxAssets.fromMeshBuilder(MeshBuilder.buildMuzzleFlash());
        cube = GxAssets.fromMeshBuilder(MeshBuilder.buildTracerCube());
        for (int lv = 1; lv <= 3; lv++) {
            vests[lv] = GxAssets.fromMeshBuilder(MeshBuilder.buildArmorVestOverlay(lv));
            helmets[lv] = GxAssets.fromMeshBuilder(MeshBuilder.buildHelmetOverlay(lv));
        }
        ocean = buildOceanGrid();
        for (int t = 13; t <= 16; t++) texExtra[t] = GxAssets.loadTexture(ctx, "textures/tex_" + t + ".jpg", texWhite);
        island = new IslandRenderer(this);
        island.initGl(ctx);
        island.treeFull = oak;
        texLobby = GxAssets.loadTexture(ctx, "ui/lobby_bg.jpg", texWhite);
        {
            MeshBuilder qb = new MeshBuilder();
            qb.quad(-1f, -1f, 0f, 0f, 1f,  1f, -1f, 0f, 1f, 1f,  1f, 1f, 0f, 1f, 0f,  -1f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 1f, 1f, 1f);
            lobbyQuad = GxAssets.fromMeshBuilder(qb.build());
        }

        synchronized (gs) {
            rebuildWorld();
            gs.mapDirty = false;
        }
        lastFrameNs = System.nanoTime();
    }

    private void fetchUniforms(int prog, int[] u) {
        String[] names = {"uVP", "uModel", "uLightVP", "uTime", "uMode", "uTex", "uShadowMap", "uTint", "uUnlit",
                "uCamPos", "uSunDir", "uSpec", "uRim", "uShadowOn", "uShadowTexel", "uFogCol", "uBones",
                "uInst", "uDet0", "uDet1", "uNrm", "uNrm1", "uNrmOn", "uFogParams"};
        for (int i = 0; i < names.length; i++) u[i] = GLES30.glGetUniformLocation(prog, names[i]);
    }

    private GxAssets.GpuMesh buildOceanGrid() {
        // 64x64 tessellated ocean plane (600m) centred on the island, vertex-displaced in the shader
        int N = 64;
        float size = 600f, half = size * 0.5f, c = 40f;
        float[] d = new float[N * N * 6 * 11];
        int k = 0;
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                float x0 = c - half + size * i / N, x1 = c - half + size * (i + 1) / N;
                float z0 = c - half + size * j / N, z1 = c - half + size * (j + 1) / N;
                float[][] q = {{x0, z0}, {x1, z1}, {x1, z0}, {x0, z0}, {x0, z1}, {x1, z1}};
                for (float[] v : q) {
                    d[k++] = v[0]; d[k++] = -0.35f; d[k++] = v[1];
                    d[k++] = 0f; d[k++] = 1f; d[k++] = 0f;
                    d[k++] = 0.78f; d[k++] = 0.92f; d[k++] = 1.0f;
                    d[k++] = 0f; d[k++] = 0f;
                }
            }
        }
        return GxAssets.uploadStatic(d, k / 11);
    }

    private void rebuildWorld() {
        for (int i = 0; i < world.length; i++) {
            if (world[i] != null) GLES30.glDeleteBuffers(1, new int[]{world[i].vbo}, 0);
            world[i] = null;
        }
        if (horizon != null) GLES30.glDeleteBuffers(1, new int[]{horizon.vbo}, 0);
        if (grass != null) GLES30.glDeleteBuffers(1, new int[]{grass.vbo}, 0);
        horizon = null;
        grass = null;
        if (gs.map.terrain != null && gs.map.big != null) {
            if (island != null) island.attach(gs.map, ctx);
            updateProjection(currentFov > 1f ? currentFov : 68f);
            return;
        }
        if (island != null) island.detach();
        updateProjection(currentFov > 1f ? currentFov : 68f);
        WorldBuilder.WorldMeshes wm = WorldBuilder.buildWorld(gs.map);
        for (int t = 0; t < WorldBuilder.NUM_TEX; t++) world[t] = GxAssets.fromMeshBuilder(wm.byTex[t]);
        horizon = GxAssets.fromMeshBuilder(wm.skyHorizon);
        int[] cnt = new int[1];
        float[] blades = WorldBuilder.buildGrassBlades(gs.map, cnt);
        grass = cnt[0] > 0 ? GxAssets.uploadStatic(blades, cnt[0]) : null;
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        vpW = Math.max(1, width);
        vpH = Math.max(1, height);
        GLES30.glViewport(0, 0, vpW, vpH);
        updateProjection(68f);
    }

    private float tanHalfV = 0.7f, tanHalfH = 1.2f;
    /** v10 perf: view-space sphere test for per-object loops (vehicles, bots, deco). Always true in the shadow pass. */
    private boolean inView(float x, float y, float z, float r) {
        if (shadowPass) return true;
        float px = x - camPos[0], py = y - camPos[1], pz = z - camPos[2];
        float vz = -(viewMat[2] * px + viewMat[6] * py + viewMat[10] * pz);   // depth along the view direction
        if (vz < -r) return false;
        float vx = viewMat[0] * px + viewMat[4] * py + viewMat[8] * pz;
        float vy = viewMat[1] * px + viewMat[5] * py + viewMat[9] * pz;
        float slackH = r * 1.6f, slackV = r * 1.3f;            // generous (r / cos(half-fov))
        return Math.abs(vx) <= vz * tanHalfH + slackH && Math.abs(vy) <= vz * tanHalfV + slackV;
    }

    private void updateProjection(float fovDeg) {
        currentFov = fovDeg;
        tanHalfV = (float) Math.tan(Math.toRadians(fovDeg * 0.5f));
        tanHalfH = tanHalfV * vpW / (float) Math.max(1, vpH);
        boolean big = bigMap();
        Matrix.perspectiveM(projMat, 0, fovDeg, vpW / (float) vpH, big ? 0.1f : 0.08f, big ? 2400f : 320f);
    }

    // ================================================================ FRAME
    /** v10: keep only the player's hero, the lobby preview and this match's 7 bot heroes on the GPU. */
    private void syncHeroes(int maxLoads) {
        if (humCtx == null) return;
        boolean[] want = new boolean[Heroes.COUNT];
        want[Math.max(0, Math.min(Heroes.COUNT - 1, gs.playerHuman))] = true;
        if (gs.heroPreview >= 0 && gs.heroPreview < Heroes.COUNT) want[gs.heroPreview] = true;
        for (int b : gs.botPool) if (b >= 0 && b < Heroes.COUNT) want[b] = true;
        int loaded = 0;
        for (int h = 0; h < Heroes.COUNT; h++) if (humLoaded[h]) loaded++;
        for (int h = 0; h < Heroes.COUNT && loaded > 10; h++) {
            if (humLoaded[h] && !want[h]) { freeHero(h); loaded--; }
        }
        for (int h = 0; h < Heroes.COUNT && maxLoads > 0; h++) {
            if (!want[h] || humLoaded[h]) continue;
            humLoaded[h] = true; maxLoads--;
            try {
                android.content.res.AssetManager am = humCtx.getAssets();
                hum[h] = GxAssets.loadSkinned(am, "models/hum_" + HUMAN_IDS[h] + ".gxm");
                humLod[h] = GxAssets.loadSkinned(am, "models/hum_" + HUMAN_IDS[h] + "_lod1.gxm");
                humTex[h] = GxAssets.loadTextureScaled(humCtx, "textures/hum_" + HUMAN_IDS[h] + (humSmallRam ? "_lo.jpg" : ".jpg"), 1, texWhite);
            } catch (Throwable t) { hum[h] = null; humLod[h] = null; }
        }
    }

    // ---- v10 zipline cables: one static mesh (cross-shaped steel strip, parabolic sag), built once per map
    private GxAssets.GpuMesh zipCable;
    private Level.MapDef zipCableMap;
    private void drawZipCables() {
        Level.MapDef m = gs.map;
        if (m == null || m.ziplines.isEmpty()) return;
        if (zipCableMap != m) {
            zipCableMap = m;
            MeshBuilder mb = new MeshBuilder();
            float[] a = new float[3], b = new float[3];
            for (float[] z : m.ziplines) {
                int n = Math.max(24, (int) (z[7] / 4f));
                float dx = (z[3] - z[0]) / z[7], dz = (z[5] - z[2]) / z[7];
                float sx = -dz, sz = dx, wv = 0.045f, wh = 0.045f;
                for (int i = 0; i < n; i++) {
                    BigMap.zipPoint(z, i / (float) n, a); BigMap.zipPoint(z, (i + 1) / (float) n, b);
                    // vertical strip (visible from the side) + horizontal strip (visible from above/below)
                    mb.quad(a[0], a[1] - wv, a[2], 0, 0, b[0], b[1] - wv, b[2], 1, 0, b[0], b[1] + wv, b[2], 1, 1, a[0], a[1] + wv, a[2], 0, 1,
                            sx, 0f, sz, 0.16f, 0.17f, 0.19f);
                    mb.quad(a[0], a[1] + wv, a[2], 0, 1, b[0], b[1] + wv, b[2], 1, 1, b[0], b[1] - wv, b[2], 1, 0, a[0], a[1] - wv, a[2], 0, 0,
                            -sx, 0f, -sz, 0.16f, 0.17f, 0.19f);
                    mb.quad(a[0] - sx * wh, a[1], a[2] - sz * wh, 0, 0, a[0] + sx * wh, a[1], a[2] + sz * wh, 1, 0,
                            b[0] + sx * wh, b[1], b[2] + sz * wh, 1, 1, b[0] - sx * wh, b[1], b[2] - sz * wh, 0, 1,
                            0f, 1f, 0f, 0.22f, 0.23f, 0.25f);
                }
            }
            try { zipCable = GxAssets.fromMeshBuilder(mb.build()); } catch (Throwable t) { zipCable = null; }
        }
        if (zipCable == null) return;
        drawStatic(zipCable, texWhite, IDENTITY, 1f, 1f, 1f, 1f, 0f, 0.7f, 0.25f, 0);   // culling is globally off
    }

    private void freeHero(int h) {
        humLoaded[h] = false;
        GxAssets.SkinnedMesh[] ms = {hum[h], humLod[h]};
        for (GxAssets.SkinnedMesh m : ms) if (m != null) GLES30.glDeleteBuffers(2, new int[]{m.vbo, m.ibo}, 0);
        if (humTex[h] != 0 && humTex[h] != texWhite) GLES30.glDeleteTextures(1, new int[]{humTex[h]}, 0);
        hum[h] = null; humLod[h] = null; humTex[h] = 0;
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        // v8.1: a rare glitch in one frame must never kill the whole match
        try {
            frameImpl();
        } catch (OutOfMemoryError oom) {
            CrashGuard.recovered("frame/OOM", oom);
            System.gc();
        } catch (RuntimeException ex) {
            CrashGuard.recovered("frame", ex);
            lastFrameNs = System.nanoTime();
        }
        if (hud != null) hud.postInvalidate();
    }

    private void frameImpl() {
        // v7: let the UI thread (touch / HUD draw) grab the shared lock first - avoids input-dispatch ANRs
        yieldToUi();
        long now = System.nanoTime();
        float dt = (now - lastFrameNs) * 1e-9f;
        lastFrameNs = now;
        if (dt < 0f || dt > (LOW_TIER ? 0.6f : 0.1f)) dt = 0.016f;
        while (LOW_TIER && dt > 0.1f) { gs.update(0.1f); dt -= 0.1f; }   // emulator: keep real-time pace

        gs.update(dt);
        for (int k = 1; k < GameState.qaSpeed; k++) gs.update(dt);
        syncHeroes(gs.screen == GameState.SCREEN_PLAYING ? 1 : 2);
        if (!LOW_TIER && gs.graphicsQuality != appliedQuality) {
            final int q = gs.graphicsQuality;
            appliedQuality = q;
            post(new Runnable() { @Override public void run() { applyRenderScale(q); } });
        }

        yieldToUi();
        synchronized (gs) {
            if (gs.mapDirty) {
                rebuildWorld();
                gs.mapDirty = false;
            }
            if (gs.awaitGpu && !gs.mapDirty) {
                // warm up terrain + nearby building chunks while the loading screen is still up
                if (bigMap()) {
                    float wx = gs.posX, wz = gs.posZ;
                    if (gs.br != null && gs.br.planeActive) { wx = gs.br.planeX; wz = gs.br.planeZ; }
                    island.stream(wx, wz);
                }
                gs.awaitGpu = false;
                gs.loadProgress = 1f;
                gs.screen = GameState.SCREEN_PLAYING;
                lastFrameNs = System.nanoTime();
            }
            renderFrame();
            System.arraycopy(vpMat, 0, gs.lastViewProj, 0, 16);
            gs.viewProjValid = true;
            updateAudioCues();
        }
        dbgFrames++;
        dbgAccum += dt;
        if (dbgAccum > 5f) {
            android.util.Log.i("GXDeadZone", "perf: " + (int) (dbgFrames / dbgAccum) + " fps, screen=" + gs.screen
                    + " glErr=0x" + Integer.toHexString(GLES30.glGetError()));
            dbgFrames = 0;
            dbgAccum = 0f;
        }
    }
    private int dbgFrames = 0;
    private static void yieldToUi() {
        for (int spin = 0; spin < 25 && HudView.uiWaiting.get() > 0; spin++) {
            try { Thread.sleep(1); } catch (InterruptedException ignored) { return; }
        }
    }
    private float dbgAccum = 0f;

    private void updateAudioCues() {
        if (gs.screen != GameState.SCREEN_PLAYING) { gs.sound.stopPlaneLoop(); gs.sound.stopWind(); return; }
        // BR airborne loops
        if (gs.airPhase == GameState.AIR_PLANE) {
            gs.sound.startPlaneLoop();
        } else if (gs.airPhase == GameState.AIR_FREEFALL) {
            float sp = (float) Math.sqrt(gs.velX * gs.velX + gs.velY * gs.velY + gs.velZ * gs.velZ);
            gs.sound.setWind(Math.min(1f, 0.35f + sp / 90f), 0.8f + sp / 160f);
        } else if (gs.airPhase == GameState.AIR_CHUTE) {
            gs.sound.setWind(0.22f, 0.75f);
        } else {
            gs.sound.stopPlaneLoop();
            gs.sound.stopWind();
        }
        // Player footsteps synced to the gait cycle (surface aware: grass / concrete / wood)
        if (gs.drivingVehicle == null && gs.onGround && gs.playerSpeedBlend > 0.15f) {
            float ph = gs.playerAnimPhase / (float) Math.PI;
            if ((int) Math.floor(ph) != (int) Math.floor(prevStepPhase)) {
                float gy = gs.groundY(gs.posX, gs.posZ);
                int surf;
                if (gs.posY > gy + 2.5f) surf = SoundEngine.FS_WOOD;
                else if (gs.posY > gy + 0.15f || onRoad(gs.posX, gs.posZ)) surf = SoundEngine.FS_CONCRETE;
                else surf = SoundEngine.FS_GRASS;
                gs.sound.playFootstep(surf, gs.isSprinting);
            }
            prevStepPhase = ph;
        } else {
            prevStepPhase = gs.playerAnimPhase / (float) Math.PI;
        }
        // Spatialised enemy gunfire
        float rx = (float) Math.cos(gs.yaw), rz = -(float) Math.sin(gs.yaw);
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            Float prev = lastEnemyFlash.get(e);
            float pf = prev == null ? 0f : prev;
            if (e.alive && e.muzzleFlash > 0f && pf <= 0f) {
                float dx = e.x - gs.posX, dz = e.z - gs.posZ;
                float dist = (float) Math.sqrt(dx * dx + dz * dz);
                float pan = dist > 0.01f ? -(dx * rx + dz * rz) / dist : 0f;
                gs.sound.playSpatialGunshot(e.weaponType, dist, pan);
            }
            lastEnemyFlash.put(e, e.muzzleFlash);
        }
        if (lastEnemyFlash.size() > 64) lastEnemyFlash.clear();
    }

    private boolean onRoad(float x, float z) {
        for (int i = 0; i < gs.map.roads.size(); i++) {
            Level.RoadRect r = gs.map.roads.get(i);
            if (x >= r.x0 && x <= r.x1 && z >= r.z0 && z <= r.z1) return true;
        }
        return false;
    }

    private void renderFrame() {
        boolean inLobby = isMenu(gs.screen);
        boolean drawPlayerBody = computeCamera(inLobby);
        Matrix.multiplyMM(vpMat, 0, projMat, 0, viewMat, 0);
        Matrix.invertM(invVP, 0, vpMat, 0);
        Matrix.invertM(invView, 0, viewMat, 0);
        camPos[0] = invView[12]; camPos[1] = invView[13]; camPos[2] = invView[14];
        if (bigMap()) updateFog();
        { float fx = -invView[8], fz = -invView[10]; float fl = (float) Math.sqrt(fx * fx + fz * fz); if (fl > 1e-3f) { camFwdX = fx / fl; camFwdZ = fz / fl; } }
        if (bigMap()) island.stream(camPos[0], camPos[2]);

        // ---- 1. Shadow map pass ----
        float focusX, focusZ;
        if (inLobby) { focusX = 0f; focusZ = 0f; }
        else if (gs.drivingVehicle != null) { focusX = gs.drivingVehicle.x; focusZ = gs.drivingVehicle.z; }
        else {
            focusX = gs.posX + (float) Math.sin(gs.yaw) * 10f;
            focusZ = gs.posZ + (float) Math.cos(gs.yaw) * 10f;
        }
        setupLight(focusX, focusZ);
        if (shadowsOk && (gs.graphicsQuality > 0 || isMenu(gs.screen))) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo);
            GLES30.glViewport(0, 0, SHADOW_SIZE, SHADOW_SIZE);
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT);
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL);
            GLES30.glPolygonOffset(1.6f, 4.0f);
            shadowPass = true;
            GLES30.glUseProgram(progDepthStatic);
            if (uDSInst >= 0) GLES30.glUniform1i(uDSInst, 0);
            drawScene(inLobby, drawPlayerBody, focusX, focusZ);
            shadowPass = false;
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
            GLES30.glViewport(0, 0, vpW, vpH);
        }

        // ---- 2. Main pass ----
        GLES30.glClearColor(0.62f, 0.78f, 0.94f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);
        drawSky();
        bindLitProgram(progStatic, uS);
        drawScene(inLobby, drawPlayerBody, focusX, focusZ);

        if (!inLobby) {
            boolean sniperLens = ((gs.currentWeapon == GameState.W_AWM || gs.currentWeapon == GameState.W_SCAR) && gs.scopeBlend > 0.55f);
            if (!drawPlayerBody && gs.drivingVehicle == null && !sniperLens && gs.airPhase == GameState.AIR_NONE) drawFirstPersonWeapon();
        }
    }

    private void setupLight(float fx, float fz) {
        // Texel-snapped orthographic sun frustum (kills shadow shimmering while moving)
        float texel = (SHADOW_HALF * 2f) / SHADOW_SIZE;
        fx = (float) Math.floor(fx / texel) * texel;
        fz = (float) Math.floor(fz / texel) * texel;
        float d = 70f;
        float fy = bigMap() ? gs.groundY(fx, fz) : 0f;
        Matrix.setLookAtM(lightView, 0, fx + SUN[0] * d, fy + SUN[1] * d, fz + SUN[2] * d, fx, fy, fz, 0f, 1f, 0f);
        Matrix.orthoM(lightProj, 0, -SHADOW_HALF, SHADOW_HALF, -SHADOW_HALF, SHADOW_HALF, 1f, 160f);
        Matrix.multiplyMM(lightVP, 0, lightProj, 0, lightView, 0);
    }

    private void drawSky() {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(false);
        GLES30.glUseProgram(progSky);
        for (int i = 0; i < 5; i++) GLES30.glDisableVertexAttribArray(i);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glUniformMatrix4fv(uSkyInvVP, 1, false, invVP, 0);
        GLES30.glUniform3f(uSkyCam, camPos[0], camPos[1], camPos[2]);
        GLES30.glUniform3f(uSkySun, SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform1f(uSkyTime, gs.clock);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glDepthMask(true);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
    }

    private void bindLitProgram(int prog, int[] u) {
        GLES30.glUseProgram(prog);
        GLES30.glUniformMatrix4fv(u[U_VP], 1, false, vpMat, 0);
        GLES30.glUniformMatrix4fv(u[U_LIGHTVP], 1, false, lightVP, 0);
        if (u[U_TIME] >= 0) GLES30.glUniform1f(u[U_TIME], gs.clock);
        GLES30.glUniform1i(u[U_TEX], 0);
        GLES30.glUniform1i(u[U_SHADOW], 1);
        GLES30.glUniform3f(u[U_CAM], camPos[0], camPos[1], camPos[2]);
        GLES30.glUniform3f(u[U_SUN], SUN[0], SUN[1], SUN[2]);
        GLES30.glUniform1f(u[U_SHADOWON], shadowsOk && (gs.graphicsQuality > 0 || isMenu(gs.screen)) ? 1f : 0f);
        GLES30.glUniform1f(u[U_TEXEL], 1f / SHADOW_SIZE);
        GLES30.glUniform3f(u[U_FOG], 0.70f, 0.83f, 0.96f);
        GLES30.glUniform1i(u[U_MODE], 0);
        if (u[U_INST] >= 0) GLES30.glUniform1i(u[U_INST], 0);
        if (u[U_NRMON] >= 0) GLES30.glUniform1f(u[U_NRMON], 0f);
        if (u[U_DET0] >= 0) GLES30.glUniform1i(u[U_DET0], 2);
        if (u[U_DET1] >= 0) GLES30.glUniform1i(u[U_DET1], 3);
        if (u[U_NRM] >= 0) GLES30.glUniform1i(u[U_NRM], 4);
        if (u[U_NRM1] >= 0) GLES30.glUniform1i(u[U_NRM1], 5);
        if (u[U_FOGP] >= 0) {
            if (bigMap()) GLES30.glUniform2f(u[U_FOGP], fogStart, fogDens);
            else GLES30.glUniform2f(u[U_FOGP], 32f, 0.011f);
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowsOk ? shadowTex : 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
    }

    // ================================================================ CAMERA (TPP spring-arm / FPP / vehicle / lobby)
    private boolean computeCamera(boolean inLobby) {
        float targetFov;
        if (inLobby) targetFov = 46f;
        else if (gs.airPhase == GameState.AIR_PLANE) targetFov = 70f;
        else if (gs.airPhase == GameState.AIR_FREEFALL) targetFov = 78f;
        else if (gs.airPhase == GameState.AIR_CHUTE) targetFov = 72f;
        else if (gs.drivingVehicle != null) targetFov = 72f + Math.min(8f, Math.abs(gs.drivingVehicle.speed) * 0.5f);
        else targetFov = 68f + (GameState.SCOPE_FOV[gs.currentWeapon] - 68f) * gs.scopeBlend + (gs.isSprinting ? 4f : 0f);
        if (Math.abs(targetFov - currentFov) > 0.08f) updateProjection(currentFov + (targetFov - currentFov) * 0.25f);

        if (inLobby) {
            // Lobby showcase: soldier on the hangar platform (backdrop billboard), gentle breathing dolly
            float sway = (float) Math.sin(gs.clock * 0.3f) * 0.06f;
            Matrix.setLookAtM(viewMat, 0, sway, 1.0f, -4.2f + (float) Math.sin(gs.clock * 0.21f) * 0.05f, 0f, 0.95f, 0f, 0f, 1f, 0f);
            return true;
        }
        if (gs.airPhase != GameState.AIR_NONE && gs.br != null) {
            // Free-look orbit camera around the plane / skydiver (BGMI style)
            float cp = (float) Math.cos(gs.pitch), sp = (float) Math.sin(gs.pitch);
            float lx = (float) Math.sin(gs.yaw) * cp, ly = sp, lz = (float) Math.cos(gs.yaw) * cp;
            float tx, ty, tz, dist;
            if (gs.airPhase == GameState.AIR_PLANE) {
                tx = gs.br.planeX; ty = gs.br.planeY + 2f; tz = gs.br.planeZ; dist = 34f;
            } else {
                tx = gs.posX; ty = gs.posY + (gs.airPhase == GameState.AIR_CHUTE ? 2.4f : 0.8f); tz = gs.posZ;
                dist = gs.airPhase == GameState.AIR_CHUTE ? 11.5f : 4.6f;
            }
            float ex = tx - lx * dist, ey = ty - ly * dist + 1.2f, ez = tz - lz * dist;
            float gmin = gs.groundY(ex, ez) + 1.0f;
            if (ey < gmin) ey = gmin;
            Matrix.setLookAtM(viewMat, 0, ex, ey, ez, tx + lx * 6f, ty + ly * 6f, tz + lz * 6f, 0f, 1f, 0f);
            return gs.airPhase != GameState.AIR_PLANE;
        }
        if (gs.drivingVehicle != null) {
            GameState.Vehicle v = gs.drivingVehicle;
            float fx = (float) Math.sin(gs.yaw), fz = (float) Math.cos(gs.yaw);
            int vt = VehicleTypes.clampType(v.type);
            float back = VehicleTypes.CAM_BACK[vt] + Math.min(1.6f, Math.abs(v.speed) * 0.07f);
            float up = VehicleTypes.CAM_UP[vt];
            float wallT = gs.raycastWorld3D(v.x, v.y + up * 0.7f, v.z, -fx, 0.22f, -fz, back, null);
            float d = Math.max(1.8f, Math.min(back, wallT - 0.35f));
            float lookY = v.y + Math.max(1.0f, VehicleTypes.HEIGHT[vt] * 0.55f);
            float ey = v.y + up;
            float gmin = gs.groundY(v.x - fx * d, v.z - fz * d) + 0.8f;
            if (ey < gmin) ey = gmin;
            Matrix.setLookAtM(viewMat, 0, v.x - fx * d, ey, v.z - fz * d, v.x + fx * 4f, lookY, v.z + fz * 4f, 0f, 1f, 0f);
            return false;
        }
        float eyeY = gs.getPlayerEyeY();
        float fx = (float) (Math.cos(gs.pitch) * Math.sin(gs.yaw));
        float fy = (float) Math.sin(gs.pitch);
        float fz = (float) (Math.cos(gs.pitch) * Math.cos(gs.yaw));
        float rx = (float) Math.cos(gs.yaw), rz = -(float) Math.sin(gs.yaw);
        float shakeX = (float) Math.sin(gs.clock * 46f) * gs.screenShake * 0.04f;
        float shakeY = (float) Math.cos(gs.clock * 53f) * gs.screenShake * 0.04f;
        // BGMI/FF: aiming down sights always drops into the first-person sight picture
        float adsK = Math.max(0f, Math.min(1f, (gs.scopeBlend - 0.15f) / 0.5f));
        float effTpp = gs.tppBlend * (1f - adsK);
        if (effTpp > 0.05f) {
            // Over-the-right-shoulder camera (note: character +X is its LEFT, so shoulder offset uses -right)
            float shoulderOff = (0.55f - gs.scopeBlend * 0.18f) * effTpp;
            float backDist = (2.65f - gs.scopeBlend * 1.10f) * effTpp;
            float pivX = gs.posX + rx * shoulderOff;
            float pivY = eyeY + 0.10f * effTpp + shakeY;
            float pivZ = gs.posZ + rz * shoulderOff;
            float cdx = -fx, cdy = -fy + 0.10f, cdz = -fz;
            float len = (float) Math.sqrt(cdx * cdx + cdy * cdy + cdz * cdz);
            cdx /= len; cdy /= len; cdz /= len;
            float hitT = gs.raycastWorld3D(pivX, pivY, pivZ, cdx, cdy, cdz, backDist + 0.3f, null);
            float safe = Math.max(0.25f, Math.min(backDist, hitT - 0.25f));
            Matrix.setLookAtM(viewMat, 0, pivX + cdx * safe + shakeX, pivY + cdy * safe, pivZ + cdz * safe,
                    gs.posX + fx * 28f, eyeY + fy * 28f, gs.posZ + fz * 28f, 0f, 1f, 0f);
            return safe > 0.55f;
        }
        float bobY = (float) Math.abs(Math.sin(gs.walkBobPhase)) * 0.032f * gs.walkBobAmp;
        float camX = gs.posX + shakeX, camY = eyeY - bobY + shakeY, camZ = gs.posZ;
        Matrix.setLookAtM(viewMat, 0, camX, camY, camZ, camX + fx, camY + fy, camZ + fz, 0f, 1f, 0f);
        return false;
    }

    // ================================================================ SCENE (shared by shadow + main pass)
    private void drawScene(boolean inLobby, boolean drawPlayerBody, float focusX, float focusZ) {
        // World geometry
        Matrix.setIdentityM(modelMat, 0);
        if (inLobby) { drawLobbyShowcase(); return; }
        if (bigMap()) {
            drawIsland(inLobby, focusX, focusZ);
        } else {
        if (!shadowPass && horizon != null) drawStatic(horizon, texWhite, modelMat, 1f, 1f, 1f, 1f, 0.55f, 0f, 0f, 0);
        if (!shadowPass && ocean != null) drawStatic(ocean, texOcean, modelMat, 1f, 1f, 1f, 1f, 0f, 1f, 0f, 2);
        for (int t = 1; t < WorldBuilder.NUM_TEX; t++) {
            if (world[t] == null) continue;
            if (shadowPass && t == 9) continue; // ground plane only receives
            float spec = (t == 3 || t == 7 || t == 10) ? 0.35f : (t == 11 ? 0.25f : 0.12f);
            drawStatic(world[t], texIds[t], modelMat, 1f, 1f, 1f, 1f, 0f, spec, 0f, 0);
        }
        if (!shadowPass && grass != null) drawStatic(grass, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.05f, 0f, 1);

        // Props: palms / spreading trees, boulders, weapon crates, fuel barrels
        for (int i = 0; i < gs.map.props.size(); i++) {
            Level.EnvProp pr = gs.map.props.get(i);
            if (shadowPass && dist2(pr.x, pr.z, focusX, focusZ) > 46f * 46f) continue;
            int hsh = ((int) (pr.x * 7.3f) * 31 + (int) (pr.z * 3.7f) * 17) & 0x7fffffff;
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, pr.x, pr.y, pr.z);
            Matrix.rotateM(modelMat, 0, (hsh % 360), 0f, 1f, 0f);
            if (pr.type == 0) {
                boolean isPalm = (hsh % 3) != 0;
                float sc = 0.85f + (hsh % 7) * 0.05f;
                Matrix.scaleM(modelMat, 0, sc, sc, sc);
                drawStatic(isPalm ? palm : oak, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.08f, 0.15f, 3);
            } else if (pr.type == 1) {
                drawStatic(boulder, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.1f, 0f, 0);
            } else if (pr.type == 2) {
                Matrix.scaleM(modelMat, 0, 1.35f, 1.35f, 1.35f);
                drawStatic(crate, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.3f, 0.1f, 0);
            } else {
                drawStatic(barrel, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.45f, 0f, 0);
            }
        }
        } // !bigMap

        if (inLobby) {
            drawVehicle(0, gs.map.playerX + 2.1f, 0f, gs.map.playerZ + 3.4f, -0.58f, 0f, 0.25f);
            drawHuman = gs.heroPreview >= 0 ? gs.heroPreview : gs.playerHuman;
            drawSoldier(0, gs.map.playerX - 0.15f, 0f, gs.map.playerZ - 0.2f, (float) Math.PI + 0.22f,
                    0.02f, 0f, false, 0f, true, gs.clock * 1.4f, GameState.W_SCAR, 0f, false, false, 0f, 0.0f);
            drawHuman = -1;
            return;
        }

        for (int i = 0; i < gs.vehicles.size(); i++) {
            GameState.Vehicle v = gs.vehicles.get(i);
            if (bigMap() && dist2(v.x, v.z, camPos[0], camPos[2]) > 360f * 360f) continue;
            if (!inView(v.x, v.y + 1.2f, v.z, VehicleTypes.HALF_L[VehicleTypes.clampType(v.type)] + 1.5f)) continue;
            if (shadowPass && dist2(v.x, v.z, focusX, focusZ) > 42f * 42f) continue;
            vehPitch = v.pitch; vehRoll = v.roll + v.lean;
            vehShade = v.wrecked ? 0.18f : (v.hp < v.maxHp * 0.25f ? 0.62f : 1f);
            vehTint = v.tint;
            float vy = v.y;
            drawVehicle(v.type, v.x, vy, v.z, v.yaw, v.wheelSpin, v.steer);
            vehPitch = vehRoll = 0f; vehShade = 1f; vehTint = 0f;
            if (v == gs.drivingVehicle && !v.wrecked) drawRider(v);       // v10: driver is visible in the seat
        }

        drawTrain(focusX, focusZ);    // v10.2

        // v7: Rakshas bosses, hidden stashes, shop terminals, landmark deco, grenades
        drawV7Solids(focusX, focusZ);

        if (!shadowPass) drawPickups();

        // GX Studio shield walls (opaque stone blocks erupting from the ground; cast shadows)
        for (int i = 0; i < gs.glooWalls.size(); i++) drawShieldWall(gs.glooWalls.get(i));

        // BR: plane, airdrops, other skydivers
        if (gs.br != null) drawBrObjects();

        // Player (3rd person)
        if (drawPlayerBody && gs.airPhase != GameState.AIR_PLANE) {
            float ads = Math.max(gs.scopeBlend, (gs.fireHeld || gs.muzzleTimer > 0f) ? 0.85f : 0f);
            poseProne = gs.proneBlend;
            poseAir = gs.zipLine >= 0 ? GameState.AIR_CHUTE : gs.airPhase;     // v10: hanging from the zipline handle
            boolean swim = gs.swimming;
            float bodyYaw = (gs.tppBlend > 0.5f) ? gs.bodyYaw : gs.yaw;
            drawHuman = gs.playerHuman;
            drawGunSkin = gs.store != null ? gs.store.equippedSkin(gs.currentWeapon) : 0;
            drawTone = gs.complexion;
            drawSoldier(0, gs.posX, gs.posY - (swim ? 0.95f : 0f), gs.posZ, bodyYaw, gs.airPhase != GameState.AIR_NONE ? 0f : gs.pitch,
                    gs.playerSpeedBlend, gs.isSprinting, gs.crouchBlend, gs.onGround || swim, gs.playerAnimPhase,
                    gs.currentWeapon, gs.weaponRecoil, gs.muzzleTimer > 0f, false, 0f, ads);
            drawHuman = -1; drawGunSkin = 0; drawTone = 0;
            if (gs.airPhase == GameState.AIR_CHUTE && gs.br != null) drawChuteAt(gs.posX, gs.posY, gs.posZ, gs.bodyYaw, gs.br.chuteBlend, gs.chuteSkin);
            if (gs.zipLine >= 0 && cube != null) {          // trolley + handle bar on the cable
                float ty = gs.posY + BigMap.ZIP_HANG;
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, gs.posX, ty - 0.05f, gs.posZ);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(gs.bodyYaw), 0f, 1f, 0f);
                Matrix.scaleM(modelMat, 0, 0.16f, 0.22f, 0.42f);
                drawStatic(cube, texWhite, modelMat, 0.95f, 0.45f, 0.08f, 1f, 0f, 0.6f, 0.2f, 0);
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, gs.posX, ty - 0.42f, gs.posZ);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(gs.bodyYaw), 0f, 1f, 0f);
                Matrix.scaleM(modelMat, 0, 0.62f, 0.05f, 0.05f);
                drawStatic(cube, texWhite, modelMat, 0.12f, 0.12f, 0.13f, 1f, 0f, 0.8f, 0.2f, 0);
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, gs.posX, ty - 0.22f, gs.posZ);
                Matrix.scaleM(modelMat, 0, 0.03f, 0.4f, 0.03f);
                drawStatic(cube, texWhite, modelMat, 0.2f, 0.2f, 0.22f, 1f, 0f, 0.8f, 0.2f, 0);
            }
            poseProne = 0f;
            poseAir = 0;
        }

        // v10 MAYA decoy: a copy of the player's hero standing guard
        if (gs.decoyT > 0f && gs.screen == GameState.SCREEN_PLAYING) {
            drawHuman = gs.playerHuman;
            float dy = (float) Math.atan2(gs.posX - gs.decoyX, gs.posZ - gs.decoyZ) + (float) Math.PI;
            drawSoldier(0, gs.decoyX, gs.decoyY, gs.decoyZ, dy, 0f, 0f, false, 0f, true, gs.clock * 1.4f,
                    gs.currentWeapon, 0f, ((int) (gs.clock * 6f)) % 3 == 0, false, 0f, 0.8f);
            drawHuman = -1;
        }

        // AI squads
        float enemyR = bigMap() ? 210f : 95f;
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            if (e.airPhase == GameState.AIR_PLANE) continue;
            float d2 = dist2(e.x, e.z, camPos[0], camPos[2]);
            float rr = e.airPhase != GameState.AIR_NONE ? 600f : enemyR;
            if (d2 > rr * rr) continue;
            poseAir = e.airPhase;
            if (shadowPass && dist2(e.x, e.z, focusX, focusZ) > 40f * 40f) continue;
            if (e.airPhase == GameState.AIR_NONE && !inView(e.x, e.visualY + 0.9f, e.z, 1.6f)) continue;
            int skin = 1 + (e.type % 3);
            float ads = Math.max(0f, Math.min(1f, 1f - e.speedBlend * 2.2f)) * 0.9f;
            if (e.muzzleFlash > 0f) ads = Math.max(ads, 0.75f);
            if (e.human < 0) { int[] bp = gs.botPool; e.human = bp[(humanCounter++ * 5 + e.type) % bp.length]; }
            drawHuman = e.human;
            { int hsh = (e.netId * 0x9E3779B1) >>> 16; drawGunSkin = (hsh % 100) < 35 ? 1 + (hsh / 100) % (Store.WSKIN.length - 1) : 0; drawTone = (hsh >>> 5) % GameState.SKIN_TONES.length; }
            drawSoldier(skin, e.x, e.visualY, e.z, e.yaw, e.aimPitch, e.speedBlend, e.speedBlend > 0.8f,
                    e.crouchBlend, true, e.animPhase, e.weaponType, e.recoilKick, e.muzzleFlash > 0f,
                    e.hurtFlash > 0f, e.alive ? 0f : Math.max(0.001f, e.deathAnim), ads);
            drawHuman = -1; drawGunSkin = 0; drawTone = 0;
            if (e.airPhase == GameState.AIR_CHUTE) drawChuteAt(e.x, e.visualY, e.z, e.yaw, 1f, (i * 7 + 3) % IslandRenderer.CHUTE_SKINS);
            poseAir = 0;
        }

        if (shadowPass) return;

        // ---- Translucent pass ----
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        if (gs.gameMode == Level.MODE_CLASSIC_BR && (gs.br == null || gs.br.zone.phase >= 0)) {
            GLES30.glDepthMask(false);
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, gs.zoneCenterX, bigMap() ? -40f : 0f, gs.zoneCenterZ);
            Matrix.scaleM(modelMat, 0, gs.zoneRadius, bigMap() ? 60f : 1f, gs.zoneRadius);
            drawStatic(safeZone, texIds[8], modelMat, 0.30f, 0.78f, 1.0f, 0.30f, 0.92f, 0f, 0f, 0);
            GLES30.glDepthMask(true);
        }
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
        GLES30.glDepthMask(false);
        for (int i = 0; i < gs.tracers.size(); i++) drawTracer(gs.tracers.get(i));
        drawV7Translucent();
        for (int i = 0; i < gs.particles.size(); i++) {
            GameState.Particle pt = gs.particles.get(i);
            float a = Math.max(0f, pt.life / pt.maxLife);
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, pt.x, pt.y, pt.z);
            Matrix.scaleM(modelMat, 0, pt.size, pt.size, pt.size);
            drawStatic(cube, texWhite, modelMat, pt.r, pt.g, pt.b, a, 1f, 0f, 0f, 0);
        }
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    // ================================================================ v6 ISLAND + BR OBJECTS
    private void drawIsland(boolean inLobby, float focusX, float focusZ) {
        if (!shadowPass && ocean != null) {
            float sc = 10f;
            float ox = (float) Math.floor(camPos[0] / 50f) * 50f - 40f * sc, oz = (float) Math.floor(camPos[2] / 50f) * 50f - 40f * sc;
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, ox, 0f, oz);
            Matrix.scaleM(modelMat, 0, sc, 1f, sc);
            drawStatic(ocean, texOcean, modelMat, 1f, 1f, 1f, 1f, 0f, 1f, 0f, 2);
        }
        if (!shadowPass) {
            bindLitProgram(progStatic, uS);
            island.drawTerrain(vpMat, camPos[0], camPos[2]);
            island.drawRoads(vpMat, camPos[0], camPos[2]);
            drawZipCables();
        }
        island.drawBuildings(vpMat, camPos[0], camPos[2], focusX, focusZ, SHADOW_HALF + 6f);
        island.drawBridges(vpMat, camPos[0], camPos[2], focusX, focusZ, SHADOW_HALF + 6f);   // v10.1
        island.drawRail(vpMat, camPos[0], camPos[2], focusX, focusZ, SHADOW_HALF + 6f);      // v10.2
        island.drawVegetation(vpMat, camPos[0], camPos[2], focusX, focusZ, SHADOW_HALF + 6f);
        Matrix.setIdentityM(modelMat, 0);
    }

    private void drawLobbyShowcase() {
        if (!shadowPass && lobbyQuad != null) {
            // full-screen backdrop: a camera-facing quad 20 m out, cover-fit to the 1.79:1 artwork
            float D = 20f;
            float hh = D * (float) Math.tan(Math.toRadians(currentFov > 1f ? currentFov : 46f) * 0.5);
            float asp = vpW / (float) Math.max(1, vpH);
            float hw = hh * asp;
            float imgA = 1376f / 768f;
            if (hw / hh > imgA) hh = hw / imgA; else hw = hh * imgA;
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, 0f, 0f, -D);
            Matrix.scaleM(tmpMat, 0, hw, hh, 1f);
            Matrix.multiplyMM(modelMat, 0, invView, 0, tmpMat, 0);
            GLES30.glDepthMask(false);
            drawStatic(lobbyQuad, texLobby, modelMat, 1f, 1f, 1f, 1f, 1f, 0f, 0f, 0);
            GLES30.glDepthMask(true);
            // soft contact shadow on the platform
            if (island != null && island.smokePuff != null) {
                GLES30.glEnable(GLES30.GL_BLEND);
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
                GLES30.glDepthMask(false);
                Matrix.setIdentityM(modelMat, 0);
                Matrix.scaleM(modelMat, 0, 0.75f, 0.02f, 0.55f);
                drawStatic(island.smokePuff, texWhite, modelMat, 0f, 0f, 0f, 0.55f, 1f, 0f, 0f, 0);
                GLES30.glDepthMask(true);
                GLES30.glDisable(GLES30.GL_BLEND);
            }
        }
        float idle = gs.clock * 1.4f;
        drawHuman = gs.heroPreview >= 0 ? gs.heroPreview : gs.playerHuman;
        drawGunSkin = gs.store != null ? gs.store.equippedSkin(gs.lobbyWeapon) : 0;
        drawTone = gs.complexion;
        drawSoldier(0, 0f, 0f, 0f, (float) Math.PI + gs.lobbySpin, 0.02f, 0f, false, 0f, true, idle,
                gs.lobbyWeapon, 0f, false, false, 0f, 0f);
        drawHuman = -1; drawGunSkin = 0; drawTone = 0;
        Matrix.setIdentityM(modelMat, 0);
    }

    private void drawBrObjects() {
        BattleRoyale br = gs.br;
        if (br.planeActive) drawPlaneAt(br.planeX, br.planeY, br.planeZ, br.planeYaw);
        if (br.dropPlaneT >= 0f) {
            float yaw = (float) Math.atan2(br.dropBx - br.dropAx, br.dropBz - br.dropAz);
            drawPlaneAt(br.dropPlaneX(), 330f, br.dropPlaneZ(), yaw);
        }
        for (int i = 0; i < br.drops.size(); i++) {
            BattleRoyale.Airdrop d = br.drops.get(i);
            if (dist2(d.x, d.z, camPos[0], camPos[2]) > 900f * 900f) continue;
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, d.x, d.y, d.z);
            float fl = d.opened ? 0.6f : 1f;
            drawStatic(island.airCrate, texWhite, modelMat, fl, fl, fl, 1f, 0f, 0.4f, 0.2f, 0);
            if (!d.landed) drawChuteAt(d.x, d.y + 0.6f, d.z, 0f, 1f);
            else if (!shadowPass && !d.opened) {
                // red signal smoke column
                GLES30.glEnable(GLES30.GL_BLEND);
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
                GLES30.glDepthMask(false);
                for (int k = 0; k < 9; k++) {
                    float ph = (d.smoke * 0.35f + k / 9f) % 1f;
                    Matrix.setIdentityM(modelMat, 0);
                    Matrix.translateM(modelMat, 0, d.x + (float) Math.sin(k * 2.1f + d.smoke) * ph * 2f, d.y + 1f + ph * 26f, d.z + ph * 3f);
                    float sz = 0.6f + ph * 3.2f;
                    Matrix.scaleM(modelMat, 0, sz, sz, sz);
                    drawStatic(island.smokePuff, texWhite, modelMat, 1f, 0.25f, 0.18f, 0.55f * (1f - ph), 0.6f, 0f, 0f, 0);
                }
                GLES30.glDepthMask(true);
                GLES30.glDisable(GLES30.GL_BLEND);
            }
        }
    }

    private void drawPlaneAt(float x, float y, float z, float yaw) {
        if (island == null || island.plane == null) return;
        Matrix.setIdentityM(charRoot, 0);
        Matrix.translateM(charRoot, 0, x, y, z);
        Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(yaw), 0f, 1f, 0f);
        Matrix.rotateM(charRoot, 0, (float) Math.sin(gs.clock * 0.6f) * 1.5f, 0f, 0f, 1f);
        drawStatic(island.plane, texWhite, charRoot, 1f, 1f, 1f, 1f, 0f, 0.7f, 0.2f, 0);
        float[] ex = {-10.5f, -5.4f, 5.4f, 10.5f};
        for (float e : ex) {
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, e, 1.3f, 4.2f);
            Matrix.rotateM(tmpMat, 0, (gs.clock * 2200f) % 360f, 0f, 0f, 1f);
            Matrix.multiplyMM(modelMat, 0, charRoot, 0, tmpMat, 0);
            drawStatic(island.propeller, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.3f, 0f, 0);
        }
    }

    private void drawChuteAt(float x, float y, float z, float yaw, float open) { drawChuteAt(x, y, z, yaw, open, 0); }

    private void drawChuteAt(float x, float y, float z, float yaw, float open, int skin) {
        if (island == null || island.chute == null || open < 0.05f) return;
        int sk = Math.max(0, Math.min(IslandRenderer.CHUTE_SKINS - 1, skin));
        float ddx = x - gs.posX, ddy = y - gs.posY, ddz = z - gs.posZ;
        boolean far = ddx * ddx + ddy * ddy + ddz * ddz > 70f * 70f;        // v10.2 LOD: 4.3k tris near, 0.9k far
        GxAssets.GpuMesh m = far && island.chuteLod[sk] != null ? island.chuteLod[sk] : island.chuteSkins[sk];
        if (m == null) m = island.chute;
        // inflation: canopy snaps open with an overshoot, then breathes
        float e = open >= 1f ? 1f : 1f - (float) Math.pow(1f - open, 3) + (float) Math.sin(open * Math.PI) * 0.12f;
        float breathe = 1f + (float) Math.sin(gs.clock * 2.2f + x) * 0.015f;
        Matrix.setIdentityM(modelMat, 0);
        Matrix.translateM(modelMat, 0, x, y + 1.0f + 5.0f * e, z);
        Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(yaw), 0f, 1f, 0f);
        Matrix.rotateM(modelMat, 0, (float) Math.sin(gs.clock * 1.3f + x) * 4f, 0f, 0f, 1f);
        Matrix.rotateM(modelMat, 0, -6f + (float) Math.sin(gs.clock * 0.9f + z) * 2f, 1f, 0f, 0f);
        Matrix.scaleM(modelMat, 0, (0.3f + 0.7f * e) * breathe, 0.4f + 0.6f * e, (0.3f + 0.7f * e) * breathe);
        float glow = skin == 3 ? 0.35f : (skin == 4 ? 0.18f : (skin == 1 ? 0.08f : 0f));
        drawStatic(m, texWhite, modelMat, 1f, 1f, 1f, 1f, glow, skin == 1 ? 0.9f : 0.3f, 0.25f, 0);
    }

    /** 4x3 stone blocks; each column erupts with a stagger, overshoots and settles (scary rise). */
    private void drawShieldWall(GameState.GlooWall gw) {
        if (island == null) return;
        float k0 = gw.deployScale;
        float fl = gw.hitFlash > 0f ? 1.45f : 1f;
        float lifeFade = gw.life < 2f ? Math.max(0f, gw.life / 2f) : 1f;
        for (int c = 0; c < 4; c++) {
            float kc = clamp(k0 * 1.45f - (c == 1 || c == 2 ? 0f : 0.22f) - c * 0.03f, 0f, 1f);
            // ease-out-back for a violent overshoot, then rumble
            float e = 1f + 2.4f * (float) Math.pow(kc - 1f, 3) + 1.4f * (float) Math.pow(kc - 1f, 2);
            float rumble = kc < 1f ? (float) Math.sin(gs.clock * 70f + c) * 0.03f : 0f;
            float sink = (1f - lifeFade) * 2.4f;
            float yOff = -(1f - e) * (GameState.SHIELD_H + 0.4f) - sink + rumble;
            for (int r = 0; r < 3; r++) {
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, gw.x, gw.y + yOff, gw.z);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(gw.yaw), 0f, 1f, 0f);
                // slight tilt while erupting
                Matrix.rotateM(modelMat, 0, (1f - kc) * (c - 1.5f) * 6f, 0f, 0f, 1f);
                drawStatic(island.shieldBlocks[r * 4 + c], island.texShield, modelMat, fl, fl * 0.97f, fl * 0.95f, 1f,
                        0.12f, 0.2f, 0.25f, 0);
            }
        }
    }

    private void glooModel(GameState.GlooWall gw) {
        Matrix.setIdentityM(modelMat, 0);
        Matrix.translateM(modelMat, 0, gw.x, gw.y, gw.z);
        Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(gw.yaw), 0f, 1f, 0f);
        Matrix.scaleM(modelMat, 0, 1f, Math.max(0.02f, gw.deployScale), 1f);
    }

    private static final float PICKUP_DRAW_R = 70f;
    private float camFwdX = 0f, camFwdZ = 1f;

    private void drawPickups() {
        for (int i = 0; i < gs.pickups.size(); i++) {
            GameState.Pickup p = gs.pickups.get(i);
            if (!p.active) continue;
            if (bigMap()) {
                // v7 perf: ~2000 loot items on Erangel - only draw what is near and in front of the camera
                float pdx = p.x - camPos[0], pdz = p.z - camPos[2];
                float pd2 = pdx * pdx + pdz * pdz;
                if (pd2 > PICKUP_DRAW_R * PICKUP_DRAW_R) continue;
                if (pd2 > 36f && (pdx * camFwdX + pdz * camFwdZ) < -0.3f * (float) Math.sqrt(pd2)) continue;
            }
            float bob = (float) Math.sin(p.spin * 2.1f) * 0.07f;
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, p.x, p.y + 0.10f + bob, p.z);
            Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(p.spin), 0f, 1f, 0f);
            switch (p.type) {
                case Level.PK_MEDKIT: drawStatic(medkit, texWhite, modelMat, 1f, 1f, 1f, 1f, 0.2f, 0.4f, 0.3f, 0); break;
                case Level.PK_AMMO: drawStatic(ammo, texWhite, modelMat, 1f, 1f, 1f, 1f, 0.2f, 0.4f, 0.3f, 0); break;
                case Level.PK_GLOO: drawStatic(glooOrb, texWhite, modelMat, 1f, 1f, 1f, 1f, 0.45f, 0.6f, 0.5f, 0); break;
                case Level.PK_COIN: {
                    GxAssets.GpuMesh gm = gemMesh[HudView.gemTier(p.value)];
                    if (gm != null) {
                        // floating GX gem: point-down, slow spin, tilted so the "GX" table faces the player, sparkle pulse
                        Matrix.translateM(modelMat, 0, 0f, 0.32f, 0f);
                        Matrix.rotateM(modelMat, 0, 18f, 1f, 0f, 0f);
                        float gsz = 0.20f + 0.03f * HudView.gemTier(p.value);
                        Matrix.scaleM(modelMat, 0, gsz, gsz, gsz);
                        float sp = 0.10f + 0.12f * (0.5f + 0.5f * (float) Math.sin(gs.clock * 3.1f + p.spin * 2f));
                        drawStatic(gm, texWhite, modelMat, 1.15f, 1.15f, 1.15f, 1f, sp, 2.4f, 0.9f, 6);
                        break;
                    }
                }
                    if (coinMesh != null) { drawStatic(coinMesh, texWhite, modelMat, 1.15f, 1.1f, 1f, 1f, 0.35f, 1.2f, 0.7f, 0); break; }
                    drawStatic(ammo, texWhite, modelMat, 1.4f, 1.1f, 0.3f, 1f, 0.3f, 0.6f, 0.4f, 0); break;
                case Level.PK_FRAG:
                case Level.PK_SMOKE: {
                    boolean sm = p.type == Level.PK_SMOKE;
                    Matrix.translateM(modelMat, 0, 0f, 0.10f, 0f);
                    for (int k = 0; k < 2; k++) {
                        System.arraycopy(modelMat, 0, tmpMat, 0, 16);
                        Matrix.translateM(tmpMat, 0, k == 0 ? -0.09f : 0.09f, 0f, 0f);
                        Matrix.scaleM(tmpMat, 0, 1.7f, 1.7f, 1.7f);
                        if (sm) drawStatic(grenadeMesh, texWhite, tmpMat, 2.4f, 2.4f, 2.6f, 1f, 0.15f, 0.5f, 0.4f, 0);
                        else drawStatic(grenadeMesh, texWhite, tmpMat, 1.1f, 1.15f, 1f, 1f, 0.1f, 0.5f, 0.4f, 0);
                    }
                    break;
                }
                case Level.PK_VEST:
                    Matrix.translateM(modelMat, 0, 0f, -0.05f, 0f);
                    drawStatic(vests[2], texWhite, modelMat, 1f, 1f, 1f, 1f, 0.2f, 0.3f, 0.3f, 0);
                    break;
                case Level.PK_HELMET:
                    Matrix.translateM(modelMat, 0, 0f, -0.58f, 0f);
                    drawStatic(helmets[3], texWhite, modelMat, 1f, 1f, 1f, 1f, 0.2f, 0.3f, 0.3f, 0);
                    break;
                default: {
                    int w = (p.type == Level.PK_SHOTGUN) ? GameState.W_SHOTGUN
                            : (p.type == Level.PK_MP40 ? GameState.W_MP40
                            : (p.type == Level.PK_SCAR ? GameState.W_SCAR : GameState.W_AWM));
                    Matrix.translateM(modelMat, 0, 0f, 0.22f, -0.40f);
                    drawStatic(guns[w], texWhite, modelMat, 1.1f, 1.1f, 1.1f, 1f, 0.15f, 0.9f, 0.5f, 0);
                    break;
                }
            }
        }
    }

    // ================================================================ VEHICLES
    private float vehPitch, vehRoll;

    private float vehShade = 1f, vehTint = 0f;

    private final float[] gorRoot = new float[16], gorTmp = new float[16];

    /** v10: Blender gorilla Rakshas - knuckle-walk gait, rear-up two-fist smash, chest-beat roar, glowing eyes. */
    private void drawGorillas(float cx, float cz, float focusX, float focusZ) {
        for (int i = 0; i < gs.rakshas.mons.size(); i++) {
            Rakshas.Mon m = gs.rakshas.mons.get(i);
            if (dist2(m.x, m.z, cx, cz) > 420f * 420f) continue;
            if (shadowPass && dist2(m.x, m.z, focusX, focusZ) > 50f * 50f) continue;
            if (!inView(m.x, m.y + 2.4f, m.z, 4.5f)) continue;
            float fall = m.alive ? 0f : Math.min(1f, m.deathT / 1.3f);
            float sink = m.alive ? 0f : Math.max(0f, m.deathT - 3f) * 1.2f;
            float walk = m.alive ? Math.min(1f, (float) Math.sqrt(m.vx * m.vx + m.vz * m.vz) / 6f) : 0f;
            float ph = m.walkPh * 2.2f;
            float gait = (float) Math.sin(ph) * walk;
            float sw = m.alive ? m.swing : 0f;
            float up = Math.max(0f, sw);                     // 0..1 rear up with fists overhead
            float slam = Math.max(0f, -sw);                  // 0..0.6 fists hammering the ground
            boolean beat = m.alive && m.roarMax > 0f && m.roarMax - m.roarT < 2.4f && m.roarT > 0f && up < 0.05f;
            float bob = Math.abs((float) Math.cos(ph)) * walk * 0.22f;
            Matrix.setIdentityM(gorRoot, 0);
            Matrix.translateM(gorRoot, 0, m.x, m.y + bob - sink, m.z);
            Matrix.rotateM(gorRoot, 0, (float) Math.toDegrees(m.yaw), 0f, 1f, 0f);
            if (fall > 0f) Matrix.rotateM(gorRoot, 0, -fall * fall * 84f, 1f, 0f, 0f);
            // torso pitch about the hips: rears back while winding up, bows into the slam, rocks with the gait
            float pitch = up * 24f - slam * 30f + (beat ? 12f : 0f) + (float) Math.sin(ph * 2f) * walk * 3f;
            Matrix.translateM(gorRoot, 0, 0f, 1.5f, -0.25f);
            Matrix.rotateM(gorRoot, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(gorRoot, 0, (float) Math.sin(ph) * walk * 4f, 0f, 0f, 1f);
            Matrix.translateM(gorRoot, 0, 0f, -1.5f, 0.25f);
            float h = m.hurt > 0f ? 1.9f : 1f;
            float rage = gs.rakshas.clock % 0.5f < 0.25f && m.state == Rakshas.WINDUP ? 1.3f : 1f;
            float r = h * rage, g = h * (m.hurt > 0f ? 0.55f : 1f), b = h * (m.hurt > 0f ? 0.5f : 1f);
            float un = m.hurt > 0f ? 0.3f : 0f;
            drawStatic(gorBody, texWhite, gorRoot, r, g, b, 1f, un, 0.28f, 0.5f, 7);
            // legs (counter-rotate against the torso pitch so the feet stay planted)
            for (int s = 0; s < 2; s++) {
                float sx = s == 0 ? 1f : -1f;
                float legA = -pitch + (s == 0 ? -gait : gait) * 26f;
                Matrix.setIdentityM(gorTmp, 0);
                Matrix.translateM(gorTmp, 0, sx * 0.60f, 1.50f, -0.25f);
                Matrix.rotateM(gorTmp, 0, legA, 1f, 0f, 0f);
                Matrix.multiplyMM(modelMat, 0, gorRoot, 0, gorTmp, 0);
                drawStatic(s == 0 ? gorLegL : gorLegR, texWhite, modelMat, r, g, b, 1f, un, 0.25f, 0.5f, 7);
            }
            // arms: knuckle-walk swing / overhead fists / ground pound / alternating chest beats
            for (int s = 0; s < 2; s++) {
                float sx = s == 0 ? 1f : -1f;
                float armA = (s == 0 ? gait : -gait) * 30f;
                float inA = 0f;
                if (beat) {
                    float k = (float) Math.sin(m.roarT * 15f + s * Math.PI);
                    armA = -112f + k * 14f;
                    inA = sx * (-52f + k * 8f);
                } else if (up > 0f) {
                    armA = armA * (1f - up) - up * (170f + pitch * 0.4f);
                    inA = -sx * up * 16f;
                } else if (slam > 0f) {
                    armA = armA * (1f - slam) - slam * 30f;
                }
                if (fall > 0f) armA = armA * (1f - fall) - fall * 60f;
                Matrix.setIdentityM(gorTmp, 0);
                Matrix.translateM(gorTmp, 0, sx * 1.10f, 3.20f, 0.35f);
                if (inA != 0f) Matrix.rotateM(gorTmp, 0, inA, 0f, 1f, 0f);
                Matrix.rotateM(gorTmp, 0, armA, 1f, 0f, 0f);
                Matrix.multiplyMM(modelMat, 0, gorRoot, 0, gorTmp, 0);
                drawStatic(s == 0 ? gorArmL : gorArmR, texWhite, modelMat, r, g, b, 1f, un, 0.25f, 0.5f, 7);
            }
            if (gorEyes != null && m.alive && !shadowPass) {
                float glow = 0.85f + 0.15f * (float) Math.sin(gs.rakshas.clock * 9f) + (m.state == Rakshas.WINDUP ? 0.4f : 0f);
                drawStatic(gorEyes, texWhite, gorRoot, glow * 1.6f, glow * 0.35f, glow * 0.1f, 1f, 1f, 0f, 0f, 0);
            }
        }
    }

    private void vehMatrix(GameState.Vehicle v, float[] out) {
        Matrix.setIdentityM(out, 0);
        Matrix.translateM(out, 0, v.x, v.y, v.z);
        Matrix.rotateM(out, 0, (float) Math.toDegrees(v.yaw), 0f, 1f, 0f);
        if (v.pitch != 0f) Matrix.rotateM(out, 0, -(float) Math.toDegrees(v.pitch), 1f, 0f, 0f);
        float rl = v.roll + v.lean;
        if (rl != 0f) Matrix.rotateM(out, 0, (float) Math.toDegrees(rl), 0f, 0f, 1f);
    }

    /** v10: the player's hero sits in the driver seat (car / bike / cycle pose) or stands in the tank hatch. */
    private void drawRider(GameState.Vehicle v) {
        int t = VehicleTypes.clampType(v.type);
        int pose = VehicleTypes.SEAT_POSE[t];
        float sc = soldierScale;
        float lx = VehicleTypes.SEAT_X[t], lz = VehicleTypes.SEAT_Z[t] - (pose == 3 ? 0f : 0.10f);
        float ly = pose == 3 ? VehicleTypes.SEAT_Y[t] + 0.62f - 0.98f * sc
                : VehicleTypes.SEAT_Y[t] + (pose == 0 ? 0.10f : 0.06f) - 0.98f * sc;
        // local -> world with the full body attitude (lean on bikes, pitch on slopes)
        vehMatrix(v, tmpMat);
        float wx = tmpMat[0] * lx + tmpMat[4] * ly + tmpMat[8] * lz + tmpMat[12];
        float wy = tmpMat[1] * lx + tmpMat[5] * ly + tmpMat[9] * lz + tmpMat[13];
        float wz = tmpMat[2] * lx + tmpMat[6] * ly + tmpMat[10] * lz + tmpMat[14];
        poseSeat = pose;
        poseSeatPedal = v.wheelSpin;
        drawHuman = gs.playerHuman;
        drawSoldier(0, wx, wy, wz, v.yaw, pose == 3 ? gs.pitch : 0f, 0f, false, 0f, true, gs.playerAnimPhase,
                gs.currentWeapon, 0f, false, false, 0f, pose == 3 ? 0.6f : 0f);
        drawHuman = -1;
        poseSeat = -1;
    }

    /** Rotate bones b0..b1 about the X axis through the posed joint of bone `jb` (bind position jx,jy,jz). */
    private void rotBonesX(int b0, int b1, int jb, float jx, float jy, float jz, float ang) {
        int o = jb * 12;
        float py = poseB[o + 4] * jx + poseB[o + 5] * jy + poseB[o + 6] * jz + poseB[o + 7];
        float pz = poseB[o + 8] * jx + poseB[o + 9] * jy + poseB[o + 10] * jz + poseB[o + 11];
        float c = (float) Math.cos(ang), s = (float) Math.sin(ang);
        for (int b = b0; b <= b1; b++) {
            int q = b * 12;
            for (int col = 0; col < 4; col++) {
                float r1 = poseB[q + 4 + col], r2 = poseB[q + 8 + col];
                if (col == 3) { r1 -= py; r2 -= pz; }
                float n1 = c * r1 - s * r2, n2 = s * r1 + c * r2;
                if (col == 3) { n1 += py; n2 += pz; }
                poseB[q + 4 + col] = n1; poseB[q + 8 + col] = n2;
            }
        }
    }

    /** Seated legs: thighs forward from the hips, shins down from the knees (bind joints from soldier_bind.npz). */
    private void applySeatPose(int pose) {
        if (pose == 3) return;                      // tank commander stands in the hatch
        float thigh, knee, tl = 0f, tr = 0f;
        if (pose == 0) { thigh = -1.45f; knee = 1.35f; }
        else if (pose == 1) { thigh = -1.05f; knee = 1.30f; }
        else { thigh = -1.0f; knee = 1.25f; float p = (float) Math.sin(poseSeatPedal * 0.6f) * 0.38f; tl = p; tr = -p; }
        rotBonesX(14, 17, 14, 0.095f, 0.9802f, 0.0013f, thigh + tl);
        rotBonesX(15, 17, 15, 0.0961f, 0.5591f, 0.0142f, knee - tl * 0.6f);
        rotBonesX(18, 21, 18, -0.095f, 0.9802f, -0.0006f, thigh + tr);
        rotBonesX(19, 21, 19, -0.096f, 0.5595f, 0.0191f, knee - tr * 0.6f);
        gunHidden = true;                           // hands go to the wheel / handlebar
    }

    /** v10.2: the Vande Bharat (5 cars, LOD by distance) + animated level-crossing booms and flashing lamps. */
    private void drawTrain(float focusX, float focusZ) {
        Railway r = gs.map != null ? gs.map.railway : null;
        if (r == null || !bigMap() || trainNose == null || trainCoach == null) return;
        for (int i = 0; i < r.car.length; i++) {
            float[] c = r.car[i];
            float d2 = dist2(c[0], c[2], camPos[0], camPos[2]);
            if (d2 > 720f * 720f) continue;
            if (shadowPass) { if (dist2(c[0], c[2], focusX, focusZ) > 75f * 75f) continue; }
            else if (!inView(c[0], c[1] + 2f, c[2], c[5] + 3f)) continue;
            boolean near = !shadowPass && d2 < 95f * 95f;
            GxAssets.GpuMesh m = c[6] == 1f ? (near ? trainCoach : trainCoachL) : (near ? trainNose : trainNoseL);
            Matrix.setIdentityM(charRoot, 0);
            Matrix.translateM(charRoot, 0, c[0], c[1], c[2]);
            Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(c[3]), 0f, 1f, 0f);
            if (c[4] != 0f) Matrix.rotateM(charRoot, 0, -(float) Math.toDegrees(c[4]), 1f, 0f, 0f);
            drawStatic(m, texWhite, charRoot, 1f, 1f, 1f, 1f, 0f, 0.9f, 0.25f, 6);
        }
        if (shadowPass || boomArm == null || gs.map.terrain == null) return;
        boolean blink = ((int) (gs.clock * 2.6f) & 1) == 0;
        for (int i = 0; i < r.crossings.size(); i++) {
            float[] cr = r.crossings.get(i);
            if (dist2(cr[0], cr[1], camPos[0], camPos[2]) > 230f * 230f) continue;
            float k = r.barrier(i);
            float rdx = (float) Math.sin(cr[4]), rdz = (float) Math.cos(cr[4]);
            float tx = -rdz, tz = rdx;
            for (int sd = -1; sd <= 1; sd += 2) {
                float px = cr[0] + rdx * 4.6f * sd + tx * 4.4f * sd, pz = cr[1] + rdz * 4.6f * sd + tz * 4.4f * sd;
                float g = gs.map.terrain.height(px, pz);
                float ax = -tx * sd, az = -tz * sd;
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, px, g + 1.05f, pz);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(Math.atan2(-az, ax)), 0f, 1f, 0f);
                Matrix.rotateM(modelMat, 0, (1f - k) * 82f, 0f, 0f, 1f);
                Matrix.scaleM(modelMat, 0, 4.6f, 1f, 1f);
                drawStatic(boomArm, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.3f, 0f, 0);
                if (boomLamp != null && k > 0.02f) {
                    for (int l = -1; l <= 1; l += 2) {
                        boolean on = blink == (l > 0);
                        Matrix.setIdentityM(modelMat, 0);
                        Matrix.translateM(modelMat, 0, px + rdx * 0.22f * l, g + 2.55f, pz + rdz * 0.22f * l);
                        Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(Math.atan2(tx, tz)), 0f, 1f, 0f);
                        drawStatic(boomLamp, texWhite, modelMat, on ? 1f : 0.25f, on ? 0.12f : 0.05f, on ? 0.08f : 0.04f, 1f, on ? 1f : 0f, 0f, 0f, 0);
                    }
                }
            }
        }
    }

    private void drawVehicle(int type, float x, float y, float z, float yaw, float spin, float steer) {
        int t = VehicleTypes.clampType(type);
        Matrix.setIdentityM(charRoot, 0);
        Matrix.translateM(charRoot, 0, x, y, z);
        Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(yaw), 0f, 1f, 0f);
        if (vehPitch != 0f) Matrix.rotateM(charRoot, 0, -(float) Math.toDegrees(vehPitch), 1f, 0f, 0f);
        if (vehRoll != 0f) Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(vehRoll), 0f, 0f, 1f);
        // subtle per-vehicle paint variation (seeded) + damage / wreck darkening
        float sh = vehShade;
        float vr = sh, vg = sh, vb = sh;
        if (vehTint != 0f && sh > 0.5f) {
            float k = vehTint;
            vr *= 0.92f + 0.16f * frac(k * 3.1f); vg *= 0.92f + 0.16f * frac(k * 5.3f); vb *= 0.92f + 0.16f * frac(k * 7.7f);
        }
        float spec = sh < 0.5f ? 0.05f : (t == VehicleTypes.TANK || t == VehicleTypes.ARMORED ? 0.35f : 0.85f);
        GxAssets.GpuMesh body = vehMesh[t] != null ? vehMesh[t] : jeep;
        if (!shadowPass && uBaseYLoc >= 0) { GLES30.glUseProgram(progStatic); GLES30.glUniform1f(uBaseYLoc, y); }
        drawStatic(body, texWhite, charRoot, vr, vg, vb, 1f, 0f, spec, 0.2f, sh < 0.5f ? 0 : 9);     // v11 car paint (flakes, horizon reflections, grime)
        // emergency light bar flash
        if (!shadowPass && VehicleTypes.canSiren(t) && sh > 0.5f && ((int) (gs.clock * 4f) & 1) == 0 && muzzle != null) {
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, ((int) (gs.clock * 8f) & 1) == 0 ? 0.35f : -0.35f, VehicleTypes.HEIGHT[t] + 0.05f, t == VehicleTypes.AMBULANCE ? 1.6f : -0.1f);
            Matrix.scaleM(tmpMat, 0, 1.6f, 1.6f, 1.6f);
            Matrix.multiplyMM(modelMat, 0, charRoot, 0, tmpMat, 0);
            boolean red = ((int) (gs.clock * 8f) & 1) == 0;
            drawStatic(muzzle, texWhite, modelMat, red ? 1f : 0.2f, 0.15f, red ? 0.15f : 1f, 1f, 1f, 0f, 0f, 0);
        }
        int wm = VehicleTypes.WHEEL_MESH[t];
        if (wm < 0) return;
        float[][] wp = VehicleTypes.WHEELS[t];
        GxAssets.GpuMesh wmesh = wm == 1 ? cwheel : wheel;
        float base = wm == 1 ? 1f : 0.41f;
        float ww = VehicleTypes.WHEEL_W[t];
        for (int i = 0; i < wp.length; i++) {
            float wx = wp[i][0], wy = wp[i][1], wz = wp[i][2], r = wp[i][3];
            float sc = r / base;
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, wx, wy, wz);
            if (wz > 0f) Matrix.rotateM(tmpMat, 0, -steer * (VehicleTypes.isTwoWheel(t) ? 18f : 26f), 0f, 1f, 0f);
            Matrix.rotateM(tmpMat, 0, (float) Math.toDegrees(spin * 0.41f / Math.max(0.2f, r)), 1f, 0f, 0f);
            float sx = (wm == 1 ? sc * ww * 0.35f : sc * ww);
            if (wx > 0f) sx = -sx;
            Matrix.scaleM(tmpMat, 0, sx, sc, sc);
            Matrix.multiplyMM(modelMat, 0, charRoot, 0, tmpMat, 0);
            drawStatic(wmesh, texWhite, modelMat, sh, sh, sh, 1f, 0f, 0.3f, 0f, 0);
        }
    }

    private static float frac(float v) { return v - (float) Math.floor(v); }

    // ================================================================ v7 RENDERING
    private void drawV7Solids(float focusX, float focusZ) {
        float cx = camPos[0], cz = camPos[2];
        // ---- Rakshas bosses ----
        if (gs.rakshas != null && gorBody != null && gorArmL != null && gorLegL != null) drawGorillas(cx, cz, focusX, focusZ);
        else if (gs.rakshas != null && rakBody != null) {
            for (int i = 0; i < gs.rakshas.mons.size(); i++) {
                Rakshas.Mon m = gs.rakshas.mons.get(i);
                if (dist2(m.x, m.z, cx, cz) > 420f * 420f) continue;
                if (shadowPass && dist2(m.x, m.z, focusX, focusZ) > 50f * 50f) continue;
                float fall = m.alive ? 0f : Math.min(1f, m.deathT / 1.3f);
                float sink = m.alive ? 0f : Math.max(0f, m.deathT - 3f) * 1.2f;
                float walk = m.alive ? (float) Math.sqrt(m.vx * m.vx + m.vz * m.vz) : 0f;
                float stomp = (float) Math.abs(Math.sin(m.bob * 2.6f)) * Math.min(1f, walk * 0.25f) * 0.18f;
                Matrix.setIdentityM(charRoot, 0);
                Matrix.translateM(charRoot, 0, m.x, m.y + stomp - sink, m.z);
                Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(m.yaw), 0f, 1f, 0f);
                if (fall > 0f) Matrix.rotateM(charRoot, 0, -fall * fall * 84f, 1f, 0f, 0f);
                Matrix.rotateM(charRoot, 0, (float) Math.sin(m.bob * 1.3f) * 2.5f, 0f, 0f, 1f);
                float h = m.hurt > 0f ? 1.9f : 1f;
                float rage = gs.rakshas.clock % 0.5f < 0.25f && m.state == Rakshas.WINDUP ? 1.25f : 1f;
                drawStatic(rakBody, texWhite, charRoot, h * rage, h * (m.hurt > 0f ? 0.55f : 1f), h * (m.hurt > 0f ? 0.5f : 1f), 1f,
                        m.hurt > 0f ? 0.35f : 0f, 0.35f, 0.55f, 0);
                if (rakClub != null) {
                    float ang = m.swing >= 0f ? -m.swing * 115f : -m.swing * 70f;
                    Matrix.setIdentityM(tmpMat, 0);
                    Matrix.translateM(tmpMat, 0, 1.377f, 1.107f, 0.734f);
                    Matrix.rotateM(tmpMat, 0, ang, 1f, 0f, 0f);
                    Matrix.translateM(tmpMat, 0, -1.377f, -1.107f, -0.734f);
                    Matrix.multiplyMM(modelMat, 0, charRoot, 0, tmpMat, 0);
                    drawStatic(rakClub, texWhite, modelMat, h, h, h, 1f, 0f, 0.45f, 0.2f, 0);
                }
            }
        }
        // ---- hidden stashes ----
        if (stashChest != null) {
            for (int i = 0; i < gs.stashes.size(); i++) {
                GameState.Stash st = gs.stashes.get(i);
                float d2 = dist2(st.x, st.z, cx, cz);
                if (d2 > 85f * 85f) continue;
                if (shadowPass && dist2(st.x, st.z, focusX, focusZ) > 30f * 30f) continue;
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, st.x, st.y, st.z);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(st.yaw), 0f, 1f, 0f);
                if (st.opened) {
                    drawStatic(stashChest, texWhite, modelMat, 0.45f, 0.42f, 0.40f, 1f, 0f, 0.1f, 0f, 0);
                } else {
                    float pulse = 0.08f + 0.08f * (float) Math.sin(gs.clock * 3f + i);
                    float gl = st.tier >= 2 ? 1.12f : 1f;
                    drawStatic(stashChest, texWhite, modelMat, gl, gl, st.tier >= 2 ? 0.9f : 1f, 1f, pulse, 0.8f, 0.6f, 0);
                }
            }
        }
        // ---- shop terminals ----
        if (kioskMesh != null) {
            for (int i = 0; i < gs.kiosks.size(); i++) {
                GameState.Kiosk k = gs.kiosks.get(i);
                if (dist2(k.x, k.z, cx, cz) > 320f * 320f) continue;
                if (shadowPass && dist2(k.x, k.z, focusX, focusZ) > 40f * 40f) continue;
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, k.x, k.y, k.z);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(k.yaw), 0f, 1f, 0f);
                drawStatic(kioskMesh, texWhite, modelMat, 1f, 1f, 1f, 1f, 0.12f, 0.6f, 0.35f, 0);
            }
        }
        // ---- landmark deco (haunted house, statue) ----
        Level.MapDef map = gs.map;
        if (map != null && map.deco != null) {
            for (int i = 0; i < map.deco.size(); i++) {
                float[] d = map.deco.get(i);
                int id = (int) d[0];
                float dd = dist2(d[1], d[3], cx, cz);
                float far = id == BigMap.DECO_STATUE ? 900f : (id == BigMap.DECO_ZIPTOWER ? 560f
                        : (id >= LandmarkMeshes.FIRST ? LandmarkMeshes.drawDist(id) : 260f));
                if (dd > far * far) continue;
                float shR = id >= LandmarkMeshes.FIRST && id != LandmarkMeshes.FOOD_STALL ? 46f + LandmarkMeshes.radius(id) : 46f;
                if (shadowPass && dist2(d[1], d[3], focusX, focusZ) > shR * shR) continue;
                if (id == BigMap.DECO_GHOST) continue;     // translucent pass
                float cr = (id >= LandmarkMeshes.FIRST ? LandmarkMeshes.radius(id) + 6f : 12f) * Math.max(1f, d[5]);
                if (id == BigMap.DECO_ZIPTOWER) cr = 14f * Math.max(1f, d[5]);
                if (!inView(d[1], d[2] + cr * 0.5f, d[3], cr)) continue;
                if (id == BigMap.DECO_STATUE) {
                    soldierScale = d[5];
                    statueR = 1.65f; statueG = 1.28f; statueB = 0.42f;
                    if (d.length >= 9) { statueR = d[6] * 1.6f; statueG = d[7] * 1.6f; statueB = d[8] * 1.6f; }   // v8 bronze
                    drawSoldier(0, d[1], d[2], d[3], d[4], 0.05f, 0f, false, 0f, true, 0.4f, GameState.W_SCAR, 0f, false, false, 0f, 1f);
                    soldierScale = 1f; statueR = -1f;
                    continue;
                }
                GxAssets.GpuMesh mm = id >= 0 && id < decoMesh.length ? decoMesh[id] : null;
                if (mm == null) continue;
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, d[1], d[2], d[3]);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(d[4]), 0f, 1f, 0f);
                if (d[5] != 1f) Matrix.scaleM(modelMat, 0, d[5], d[5], d[5]);
                float glow = (id == BigMap.DECO_PUMPKIN || id == BigMap.DECO_LANTERN) ? 0.35f : 0f;
                drawStatic(mm, texWhite, modelMat, 1f, 1f, 1f, 1f, glow, 0.2f, 0.25f, 0);
            }
        }
        // ---- live grenades ----
        if (grenadeMesh != null && !shadowPass) {
            for (int i = 0; i < gs.grenades.size(); i++) {
                GameState.Grenade g = gs.grenades.get(i);
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, g.x, g.y, g.z);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(g.spin), 1f, 0.3f, 0f);
                Matrix.scaleM(modelMat, 0, 1.5f, 1.5f, 1.5f);
                if (g.type == 0) drawStatic(grenadeMesh, texWhite, modelMat, 1f, 1f, 1f, 1f, 0f, 0.5f, 0.3f, 0);
                else drawStatic(grenadeMesh, texWhite, modelMat, 1.9f, 1.9f, 2.1f, 1f, 0f, 0.5f, 0.3f, 0);
            }
        }
    }

    private void drawV7Translucent() {
        if (island == null || island.smokePuff == null) return;
        GxAssets.GpuMesh puff = island.smokePuff;
        // additive: explosion fireballs, fire baskets, rakshas embers glow
        for (int i = 0; i < gs.blasts.size(); i++) {
            float[] b = gs.blasts.get(i);
            float age = b[4] / 0.9f, r = b[3];
            float fade = 1f - age;
            // short white-hot flash core
            if (age < 0.25f) {
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, b[0], b[1] + 0.8f, b[2]);
                float fs = r * (0.10f + age * 0.6f);
                Matrix.scaleM(modelMat, 0, fs, fs, fs);
                drawStatic(puff, texWhite, modelMat, 0.9f, 0.75f, 0.45f, (0.25f - age) * 3f, 1f, 0f, 0f, 0);
            }
            // rolling orange fireball lobes
            for (int k = 0; k < 6; k++) {
                float a = k * 1.047f + b[0];
                float off = r * (0.12f + 0.22f * age);
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, b[0] + (float) Math.sin(a) * off, b[1] + 0.5f + age * r * 0.30f + (k % 2) * 0.35f, b[2] + (float) Math.cos(a) * off);
                float sz = r * (0.08f + 0.20f * (float) Math.sqrt(age));
                Matrix.scaleM(modelMat, 0, sz, sz * 0.9f, sz);
                drawStatic(puff, texWhite, modelMat, 0.85f, 0.32f + 0.2f * fade, 0.05f, 0.55f * fade * fade, 1f, 0f, 0f, 0);
            }
        }
        if (gs.map != null && gs.map.deco != null) {
            for (int i = 0; i < gs.map.deco.size(); i++) {
                float[] d = gs.map.deco.get(i);
                if ((int) d[0] != BigMap.DECO_FIRE || dist2(d[1], d[3], camPos[0], camPos[2]) > 160f * 160f) continue;
                for (int k = 0; k < 4; k++) {
                    float ph = (gs.clock * 1.6f + k * 0.25f + i * 0.13f) % 1f;
                    Matrix.setIdentityM(modelMat, 0);
                    Matrix.translateM(modelMat, 0, d[1] + (float) Math.sin(k * 2.3f + gs.clock * 3f) * 0.12f, d[2] + 0.75f + ph * 1.1f, d[3]);
                    float sz = 0.32f * (1f - ph * 0.7f);
                    Matrix.scaleM(modelMat, 0, sz, sz * 1.5f, sz);
                    drawStatic(puff, texWhite, modelMat, 1f, 0.45f + 0.3f * (1f - ph), 0.08f, 1f - ph, 1f, 0f, 0f, 0);
                }
            }
        }
        // alpha: smoke grenades (thick white clouds), wreck smoke, ghosts
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        // v10: tinted vehicle glazing (see-through, so drivers / seats / dashboards are visible)
        for (int i = 0; i < gs.vehicles.size(); i++) {
            GameState.Vehicle v = gs.vehicles.get(i);
            int t = VehicleTypes.clampType(v.type);
            if (vehGlass[t] == null || v.wrecked || dist2(v.x, v.z, camPos[0], camPos[2]) > 160f * 160f) continue;
            if (!inView(v.x, v.y + 1.2f, v.z, VehicleTypes.HALF_L[t] + 1.5f)) continue;
            vehMatrix(v, modelMat);
            drawStatic(vehGlass[t], texWhite, modelMat, 1.5f, 1.65f, 1.8f, 0.42f, 0f, 1.3f, 0.45f, 6);
        }
        for (int i = 0; i < gs.blasts.size(); i++) {
            float[] b = gs.blasts.get(i);
            float age = b[4] / 0.9f, r = b[3];
            if (age < 0.15f) continue;
            for (int k = 0; k < 5; k++) {
                float a = k * 1.26f + b[2];
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, b[0] + (float) Math.sin(a) * r * 0.25f, b[1] + 1f + age * r * 0.6f + k * 0.4f, b[2] + (float) Math.cos(a) * r * 0.25f);
                float sz = r * (0.12f + 0.28f * age);
                Matrix.scaleM(modelMat, 0, sz, sz, sz);
                drawStatic(puff, texWhite, modelMat, 0.16f, 0.14f, 0.13f, 0.55f * (1f - age), 0.4f, 0f, 0f, 0);
            }
        }
        for (int i = 0; i < gs.smokes.size(); i++) {
            GameState.SmokeCloud c = gs.smokes.get(i);
            if (dist2(c.x, c.z, camPos[0], camPos[2]) > 300f * 300f) continue;
            float grow = Math.min(1f, (c.maxLife - c.life) / 2.5f);
            float fade = Math.min(1f, c.life / 3f);
            float R = c.radius * (0.35f + 0.65f * grow);
            for (int k = 0; k < 14; k++) {
                float a = k * 2.399f, rr = R * (0.15f + 0.55f * ((k * 37) % 10) / 10f);
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, c.x + (float) Math.sin(a + gs.clock * 0.05f) * rr, c.y + 0.6f + (k % 4) * R * 0.18f, c.z + (float) Math.cos(a + gs.clock * 0.05f) * rr);
                float sz = R * (0.48f + 0.08f * (k % 3));
                Matrix.scaleM(modelMat, 0, sz, sz * 0.85f, sz);
                float g0 = 0.86f + 0.04f * (k % 3);
                drawStatic(puff, texWhite, modelMat, g0, g0, g0 + 0.02f, 0.62f * fade, 0.55f, 0f, 0f, 0);
            }
        }
        for (int i = 0; i < gs.vehicles.size(); i++) {
            GameState.Vehicle v = gs.vehicles.get(i);
            if (v.burn <= 0f && !v.wrecked) continue;
            if (dist2(v.x, v.z, camPos[0], camPos[2]) > 220f * 220f) continue;
            for (int k = 0; k < 6; k++) {
                float ph = (gs.clock * 0.3f + k / 6f + i * 0.17f) % 1f;
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, v.x + ph * 1.5f, v.y + 1.2f + ph * 9f, v.z + (float) Math.sin(k + gs.clock * 0.4f) * ph);
                float sz = 0.6f + ph * 2.4f;
                Matrix.scaleM(modelMat, 0, sz, sz, sz);
                drawStatic(puff, texWhite, modelMat, 0.12f, 0.11f, 0.10f, 0.5f * (1f - ph), 0.6f, 0f, 0f, 0);
            }
        }
        if (gs.map != null && gs.map.deco != null && decoMesh[BigMap.DECO_GHOST] != null) {
            for (int i = 0; i < gs.map.deco.size(); i++) {
                float[] d = gs.map.deco.get(i);
                if ((int) d[0] != BigMap.DECO_GHOST || dist2(d[1], d[3], camPos[0], camPos[2]) > 200f * 200f) continue;
                float t = gs.clock * 0.35f + d[4];
                Matrix.setIdentityM(modelMat, 0);
                Matrix.translateM(modelMat, 0, d[1] + (float) Math.sin(t) * 5f, d[2] + (float) Math.sin(t * 2.3f) * 0.5f, d[3] + (float) Math.cos(t * 0.8f) * 4f);
                Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(t + 1.57f), 0f, 1f, 0f);
                float a = 0.35f + 0.25f * (float) Math.sin(gs.clock * 2.1f + i);
                drawStatic(decoMesh[BigMap.DECO_GHOST], texWhite, modelMat, 0.8f, 0.95f, 1.1f, a, 0.6f, 0f, 0.8f, 0);
            }
        }
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
    }

    // ================================================================ SKINNED SOLDIER + ANIMATION BLENDING
    private void drawSoldier(int skin, float x, float y, float z, float yaw, float pitch,
                             float speed, boolean sprint, float crouch, boolean grounded, float phase,
                             int weapon, float recoil, boolean muzzleOn, boolean hurt, float death, float ads) {
        if (soldier == null || anims == null) return;
        int wIdx = (weapon >= 0 && weapon < 5) ? weapon : GameState.W_SCAR;
        buildPose(wIdx == GameState.W_USP, speed, sprint, crouch, grounded, phase, death, ads);
        if (poseSeat >= 0 && death <= 0f) applySeatPose(poseSeat);

        // Runtime upper-body pitch aiming around Spine1 + recoil kick
        if (death <= 0f && !gunHidden) {
            float aim = clamp(pitch, -1.05f, 1.05f) * (1f - clamp(poseProne, 0f, 1f) * 0.7f) + recoil * 0.06f;
            applyUpperPitch(-aim, recoil);
        }

        Matrix.setIdentityM(charRoot, 0);
        Matrix.translateM(charRoot, 0, x, y, z);
        Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(yaw), 0f, 1f, 0f);
        if (soldierScale != 1f) Matrix.scaleM(charRoot, 0, soldierScale, soldierScale, soldierScale);

        float tr = hurt ? 1.55f : 1f, tg = hurt ? 0.62f : 1f, tb = hurt ? 0.62f : 1f;
        if (statueR > 0f) { tr = statueR; tg = statueG; tb = statueB; }
        drawLod = shadowPass || dist2(x, z, camPos[0], camPos[2]) > (LOW_TIER ? 12f * 12f : 16f * 16f);
        drawSkinned(charRoot, charTex[Math.max(0, Math.min(3, skin))], tr, tg, tb);

        // Weapon locked to skeleton socket (hidden while skydiving / under canopy)
        if (gunHidden) return;
        Matrix.multiplyMM(gunWorld, 0, charRoot, 0, poseG, 0);
        drawGun(guns[wIdx], gunWorld, drawGunSkin, tr, tg, tb);

        if (muzzleOn && death <= 0f && !shadowPass) {
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, 0f, MUZZLE[wIdx][0], MUZZLE[wIdx][1]);
            Matrix.rotateM(tmpMat, 0, (gs.clock * 2900f) % 360f, 0f, 0f, 1f);
            Matrix.multiplyMM(modelMat, 0, gunWorld, 0, tmpMat, 0);
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
            GLES30.glDepthMask(false);
            drawStatic(muzzle, texWhite, modelMat, 1f, 0.92f, 0.55f, 1f, 1f, 0f, 0f, 0);
            GLES30.glDepthMask(true);
            GLES30.glDisable(GLES30.GL_BLEND);
        }
    }

    private static final int C_IDLE = 0, C_WALK = 1, C_RUN = 2, C_ADS = 3, C_CIDLE = 4, C_CWALK = 5, C_JUMP = 6, C_DEATH = 7;
    private static final int C_SPRINT = 16, C_PRONE = 17, C_CRAWL = 18, C_FREEFALL = 19, C_CHUTE = 20,
            C_SPRINT_P = 21, C_PRONE_P = 22, C_CRAWL_P = 23;
    private float poseProne = 0f;     // set by caller before drawSoldier
    private int poseAir = 0;          // GameState.AIR_*
    private boolean gunHidden = false;

    private void buildPose(boolean pistol, float speed, boolean sprint, float crouch, boolean grounded,
                           float phase, float death, float ads) {
        int base = (pistol && anims.clips >= 16) ? 8 : 0;
        int F = anims.frames;
        boolean v6 = anims.clips >= 24;
        java.util.Arrays.fill(poseB, 0f);
        java.util.Arrays.fill(poseG, 0f);
        gunHidden = false;
        if (v6 && death <= 0f && (poseAir == GameState.AIR_FREEFALL || poseAir == GameState.AIR_CHUTE)) {
            sample(poseAir == GameState.AIR_FREEFALL ? C_FREEFALL : C_CHUTE, (gs.clock * 12f + phase) % F, true);
            System.arraycopy(sampB, 0, poseB, 0, poseB.length);
            System.arraycopy(sampG, 0, poseG, 0, 16);
            gunHidden = true;
            return;
        }
        if (death > 0f) {
            sample(base + C_DEATH, Math.min(1f, death) * (F - 1), false);
            System.arraycopy(sampB, 0, poseB, 0, poseB.length);
            System.arraycopy(sampG, 0, poseG, 0, 16);
            return;
        }
        float idleFrame = (gs.clock * 7.5f) % F;
        float gaitFrame = (float) ((phase / (Math.PI * 2.0)) % 1.0);
        if (gaitFrame < 0f) gaitFrame += 1f;
        gaitFrame *= F;

        float s = clamp(speed, 0f, 1f);
        float wMove = smooth(0.06f, 0.38f, s);
        float wRun = sprint ? smooth(0.55f, 0.9f, s) : smooth(0.85f, 1.0f, s) * 0.5f;
        float c = clamp(crouch, 0f, 1f);
        float air = grounded ? 0f : 1f;

        float pr = v6 ? clamp(poseProne, 0f, 1f) : 0f;
        float wStand = (1f - c) * (1f - air) * (1f - pr);
        float wCrouch = c * (1f - air) * (1f - pr);
        accumulate(base + C_IDLE, idleFrame, true, wStand * (1f - wMove));
        accumulate(base + C_WALK, gaitFrame, true, wStand * wMove * (1f - wRun));
        if (v6 && sprint) accumulate(pistol ? C_SPRINT_P : C_SPRINT, gaitFrame, true, wStand * wMove * wRun);
        else accumulate(base + C_RUN, gaitFrame, true, wStand * wMove * wRun);
        if (pr > 0.001f) {
            float crawlW = smooth(0.03f, 0.18f, s);
            accumulate(pistol ? C_PRONE_P : C_PRONE, idleFrame, true, pr * (1f - air) * (1f - crawlW));
            accumulate(pistol ? C_CRAWL_P : C_CRAWL, gaitFrame, true, pr * (1f - air) * crawlW);
        }
        accumulate(base + C_CIDLE, idleFrame, true, wCrouch * (1f - wMove));
        accumulate(base + C_CWALK, gaitFrame, true, wCrouch * wMove);
        accumulate(base + C_JUMP, idleFrame, true, air);

        // Upper-body ADS layer (spine, arms, hands, weapon) - suppressed while sprinting
        float a = clamp(ads, 0f, 1f) * (1f - wRun * wMove) * (1f - air * 0.5f) * (1f - pr);
        if (a > 0.01f) {
            sample(base + C_ADS, idleFrame, true);
            // Re-anchor the ADS upper body onto the current locomotion/crouch Spine1 joint position
            float bx = PIVOT_BIND[0], by = PIVOT_BIND[1], bz = PIVOT_BIND[2];
            int o = 2 * 12;
            float dx = (poseB[o] - sampB[o]) * bx + (poseB[o + 1] - sampB[o + 1]) * by + (poseB[o + 2] - sampB[o + 2]) * bz + (poseB[o + 3] - sampB[o + 3]);
            float dy = (poseB[o + 4] - sampB[o + 4]) * bx + (poseB[o + 5] - sampB[o + 5]) * by + (poseB[o + 6] - sampB[o + 6]) * bz + (poseB[o + 7] - sampB[o + 7]);
            float dz = (poseB[o + 8] - sampB[o + 8]) * bx + (poseB[o + 9] - sampB[o + 9]) * by + (poseB[o + 10] - sampB[o + 10]) * bz + (poseB[o + 11] - sampB[o + 11]);
            for (int b = 2; b <= 13; b++) {
                int q = b * 12;
                sampB[q + 3] += dx;
                sampB[q + 7] += dy;
                sampB[q + 11] += dz;
                for (int k = 0; k < 12; k++) poseB[q + k] += (sampB[q + k] - poseB[q + k]) * a;
            }
            sampG[12] += dx;
            sampG[13] += dy;
            sampG[14] += dz;
            for (int k = 0; k < 16; k++) poseG[k] += (sampG[k] - poseG[k]) * a;
        }
    }

    private void accumulate(int clip, float frame, boolean loop, float w) {
        if (w <= 0.0005f) return;
        sample(clip, frame, loop);
        for (int k = 0; k < poseB.length; k++) poseB[k] += sampB[k] * w;
        for (int k = 0; k < 16; k++) poseG[k] += sampG[k] * w;
    }

    private void sample(int clip, float frame, boolean loop) {
        int F = anims.frames;
        clip = Math.max(0, Math.min(anims.clips - 1, clip));
        int f0 = (int) Math.floor(frame);
        float t = frame - f0;
        int f1 = f0 + 1;
        if (loop) { f0 = ((f0 % F) + F) % F; f1 = ((f1 % F) + F) % F; }
        else { f0 = Math.max(0, Math.min(F - 1, f0)); f1 = Math.max(0, Math.min(F - 1, f1)); }
        float[] a = anims.bones12[clip][f0], b = anims.bones12[clip][f1];
        for (int k = 0; k < sampB.length; k++) sampB[k] = a[k] + (b[k] - a[k]) * t;
        float[] ga = anims.gun16[clip][f0], gb = anims.gun16[clip][f1];
        for (int k = 0; k < 16; k++) sampG[k] = ga[k] + (gb[k] - ga[k]) * t;
    }

    /** Rotates bones 2..13 + weapon socket about the X axis through the posed Spine1 joint. */
    private void applyUpperPitch(float ang, float recoil) {
        int o = 2 * 12;
        float bx = PIVOT_BIND[0], by = PIVOT_BIND[1], bz = PIVOT_BIND[2];
        float px = poseB[o] * bx + poseB[o + 1] * by + poseB[o + 2] * bz + poseB[o + 3];
        float py = poseB[o + 4] * bx + poseB[o + 5] * by + poseB[o + 6] * bz + poseB[o + 7];
        float pz = poseB[o + 8] * bx + poseB[o + 9] * by + poseB[o + 10] * bz + poseB[o + 11];
        float c = (float) Math.cos(ang), s = (float) Math.sin(ang);
        // R = rotX(ang): rows [1 0 0; 0 c -s; 0 s c]
        for (int b = 2; b <= 13; b++) {
            // Neck/head take 70% of the pitch so the helmet tracks the aim naturally
            float k = (b == 4 || b == 5) ? 0.7f : 1f;
            float cc = (k == 1f) ? c : (float) Math.cos(ang * k);
            float ss = (k == 1f) ? s : (float) Math.sin(ang * k);
            int q = b * 12;
            for (int col = 0; col < 4; col++) {
                float r1 = poseB[q + 4 + col], r2 = poseB[q + 8 + col];
                float t1 = r1, t2 = r2;
                if (col == 3) { t1 = r1 - py; t2 = r2 - pz; }
                float n1 = cc * t1 - ss * t2;
                float n2 = ss * t1 + cc * t2;
                if (col == 3) { n1 += py; n2 += pz; }
                poseB[q + 4 + col] = n1;
                poseB[q + 8 + col] = n2;
            }
        }
        // Weapon socket (column-major 4x4)
        Matrix.setIdentityM(pitchMat, 0);
        Matrix.translateM(pitchMat, 0, px, py, pz);
        Matrix.rotateM(pitchMat, 0, (float) Math.toDegrees(ang), 1f, 0f, 0f);
        Matrix.translateM(pitchMat, 0, -px, -py, -pz);
        Matrix.multiplyMM(tmpMat2, 0, pitchMat, 0, poseG, 0);
        System.arraycopy(tmpMat2, 0, poseG, 0, 16);
        if (recoil > 0f) {
            // Kick the weapon straight back along its barrel
            poseG[12] -= poseG[8] * recoil * 0.035f;
            poseG[13] -= poseG[9] * recoil * 0.035f;
            poseG[14] -= poseG[10] * recoil * 0.035f;
        }
    }

    // ================================================================ DRAW PRIMITIVES
    /** v11: gun with its store finish (mode 8 = luminance re-colour + clear-coat reflections) */
    private void drawGun(GxAssets.GpuMesh m, float[] mat, int skin, float tr, float tg, float tb) {
        if (skin <= 0) { drawStatic(m, texWhite, mat, tr * 1.05f, tg * 1.05f, tb * 1.05f, 1f, 0f, 0.9f, 0.25f, 0); return; }
        float[] f = Store.finish(skin, gs.clock);
        drawStatic(m, texWhite, mat, tr * f[0] * 0.8f, tg * f[1] * 0.8f, tb * f[2] * 0.8f, 1f, f[3], f[4] * 0.45f, f[5] * 0.5f, 8);
    }

    private void drawStatic(GxAssets.GpuMesh m, int tex, float[] model,
                            float r, float g, float b, float a, float unlit, float spec, float rim, int mode) {
        if (m == null || m.vertexCount <= 0) return;
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, m.vbo);
        if (shadowPass) {
            GLES30.glUseProgram(progDepthStatic);
            GLES30.glUniformMatrix4fv(uDSLightVP, 1, false, lightVP, 0);
            GLES30.glUniformMatrix4fv(uDSModel, 1, false, model, 0);
            GLES30.glEnableVertexAttribArray(0);
            for (int i = 1; i < 5; i++) GLES30.glDisableVertexAttribArray(i);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 44, 0);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, m.vertexCount);
            return;
        }
        GLES30.glUseProgram(progStatic);
        GLES30.glUniformMatrix4fv(uS[U_MODEL], 1, false, model, 0);
        GLES30.glUniform4f(uS[U_TINT], r, g, b, a);
        GLES30.glUniform1f(uS[U_UNLIT], unlit);
        GLES30.glUniform1f(uS[U_SPEC], spec);
        GLES30.glUniform1f(uS[U_RIM], rim);
        GLES30.glUniform1i(uS[U_MODE], mode);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
        for (int i = 0; i < 4; i++) GLES30.glEnableVertexAttribArray(i);
        GLES30.glDisableVertexAttribArray(4);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 44, 0);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 44, 12);
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 44, 24);
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, 44, 36);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, m.vertexCount);
    }

    private void drawSkinned(float[] model, int tex, float r, float g, float b) {
        GxAssets.SkinnedMesh sm = soldier;
        if (drawHuman >= 0 && drawHuman < hum.length && hum[drawHuman] != null && statueR <= 0f) {
            sm = (drawLod && humLod[drawHuman] != null) ? humLod[drawHuman] : hum[drawHuman];
            tex = humTex[drawHuman];
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, sm.vbo);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, sm.ibo);
        if (shadowPass) {
            GLES30.glUseProgram(progDepthSkin);
            GLES30.glUniformMatrix4fv(uDKLightVP, 1, false, lightVP, 0);
            GLES30.glUniformMatrix4fv(uDKModel, 1, false, model, 0);
            GLES30.glUniform4fv(uDKBones, 66, poseB, 0);
            GLES30.glEnableVertexAttribArray(0);
            GLES30.glDisableVertexAttribArray(1);
            GLES30.glDisableVertexAttribArray(2);
            GLES30.glEnableVertexAttribArray(3);
            GLES30.glEnableVertexAttribArray(4);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 64, 0);
            GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, 64, 32);
            GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, 64, 48);
        } else {
            bindLitProgram(progSkin, uK);
            GLES30.glUniformMatrix4fv(uK[U_MODEL], 1, false, model, 0);
            GLES30.glUniform4fv(uK[U_BONES], 66, poseB, 0);
            GLES30.glUniform4f(uK[U_TINT], r, g, b, 1f);
            GLES30.glUniform1f(uK[U_UNLIT], 0f);
            GLES30.glUniform1f(uK[U_SPEC], 0.55f);
            GLES30.glUniform1f(uK[U_RIM], 0.30f);
            { float[] st = GameState.SKIN_TONES[drawTone >= 0 && drawTone < GameState.SKIN_TONES.length ? drawTone : 0];
              if (uSkinToneLoc >= 0) GLES30.glUniform3f(uSkinToneLoc, st[0], st[1], st[2]); }
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
            for (int i = 0; i < 5; i++) GLES30.glEnableVertexAttribArray(i);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 64, 0);
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 64, 12);
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 64, 24);
            GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, 64, 32);
            GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, 64, 48);
        }
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, sm.indexCount, GLES30.GL_UNSIGNED_SHORT, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES30.glDisableVertexAttribArray(4);
        if (!shadowPass) bindLitProgram(progStatic, uS);
    }

    private void drawTracer(GameState.Tracer t) {
        float dx = t.x1 - t.x0, dy = t.y1 - t.y0, dz = t.z1 - t.z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 0.05f) return;
        aimAlongZ(tmpMat2, t.x0, t.y0, t.z0, t.x1, t.y1, t.z1);
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, 0f, 0f, len * 0.5f);
        Matrix.scaleM(tmpMat, 0, 0.018f, 0.018f, len);
        Matrix.multiplyMM(modelMat, 0, tmpMat2, 0, tmpMat, 0);
        drawStatic(cube, texWhite, modelMat, t.r, t.g, t.b, t.life / t.maxLife, 1f, 0f, 0f, 0);
    }

    private void drawFirstPersonWeapon() {
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT);
        int w = gs.currentWeapon;
        float swayX = (float) Math.sin(gs.walkBobPhase) * 0.012f * gs.walkBobAmp;
        float swayY = -(float) Math.abs(Math.cos(gs.walkBobPhase)) * 0.012f * gs.walkBobAmp;
        float sb = gs.scopeBlend;
        // View-space placement: hip-fire low-right, ADS centred on the sight line
        float vx = 0.15f * (1f - sb) + swayX;
        float vy = -0.17f + 0.085f * sb + swayY - (gs.reloading ? 0.12f : 0f);
        float vz = -0.10f + gs.weaponRecoil * 0.05f;
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, vx, vy, vz);
        Matrix.rotateM(tmpMat, 0, 180f, 0f, 1f, 0f);
        Matrix.rotateM(tmpMat, 0, -(gs.weaponRecoil * 7f) + (gs.reloading ? 25f : 0f), 1f, 0f, 0f);
        Matrix.rotateM(tmpMat, 0, 4f * (1f - sb), 0f, 1f, 0f);
        Matrix.translateM(tmpMat, 0, 0f, -0.02f, -0.12f);
        Matrix.multiplyMM(modelMat, 0, invView, 0, tmpMat, 0);
        drawGun(guns[w], modelMat, gs.store != null ? gs.store.equippedSkin(w) : 0, 1f, 1f, 1f);
        if (gs.muzzleTimer > 0f) {
            Matrix.setIdentityM(tmpMat2, 0);
            Matrix.translateM(tmpMat2, 0, 0f, MUZZLE[w][0], MUZZLE[w][1]);
            Matrix.multiplyMM(gunWorld, 0, modelMat, 0, tmpMat2, 0);
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
            drawStatic(muzzle, texWhite, gunWorld, 1f, 0.92f, 0.55f, 1f, 1f, 0f, 0f, 0);
            GLES30.glDisable(GLES30.GL_BLEND);
        }
    }

    // ================================================================ MATH
    private static void aimAlongZ(float[] m, float ox, float oy, float oz, float tx, float ty, float tz) {
        float zx = tx - ox, zy = ty - oy, zz = tz - oz;
        float zl = (float) Math.sqrt(zx * zx + zy * zy + zz * zz);
        if (zl < 1e-5f) { zx = 0f; zy = 0f; zz = 1f; zl = 1f; }
        zx /= zl; zy /= zl; zz /= zl;
        float ux = 0f, uy = 1f, uz = 0f;
        if (Math.abs(zy) > 0.94f) { ux = 1f; uy = 0f; }
        float xx = uy * zz - uz * zy, xy = uz * zx - ux * zz, xz = ux * zy - uy * zx;
        float xl = (float) Math.sqrt(xx * xx + xy * xy + xz * xz);
        xx /= xl; xy /= xl; xz /= xl;
        float yx = zy * xz - zz * xy, yy = zz * xx - zx * xz, yz = zx * xy - zy * xx;
        m[0] = xx; m[1] = xy; m[2] = xz; m[3] = 0f;
        m[4] = yx; m[5] = yy; m[6] = yz; m[7] = 0f;
        m[8] = zx; m[9] = zy; m[10] = zz; m[11] = 0f;
        m[12] = ox; m[13] = oy; m[14] = oz; m[15] = 1f;
    }

    private static float dist2(float ax, float az, float bx, float bz) {
        float dx = ax - bx, dz = az - bz;
        return dx * dx + dz * dz;
    }

    private static float smooth(float e0, float e1, float x) {
        float t = clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static float[] normalize3(float x, float y, float z) {
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[]{x / l, y / l, z / l};
    }
}
