package com.godex.gxfps;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * GX Dead Zone v4.0 - True 3D OpenGL ES 2.0 Renderer (Free Fire Open-World Edition).
 * Features:
 *  - Sunlit Bermuda outdoor directional + hemisphere lighting + soft horizon mist
 *  - Multi-story world meshes (11 procedural 256x256 mipmapped textures)
 *  - Over-the-Shoulder 3rd-Person Spring-Arm Camera (with wall-collision avoidance) + FPP + Vehicle Camera + 2x/4x Scope
 *  - Exact 2-Bone Analytic Arm IK Solver (hands lock onto weapon pistol grip & handguard with 0.000m error!)
 *  - Smooth procedural human animation (idle breathing, walk, sprint, crouch-walk, jump/airborne, recoil)
 *  - Driveable 3D Jeep & Monster Pickup with spinning/steering wheels + Curved 3D Gloo Walls + Safe Zone Ring
 */
public class GameView extends GLSurfaceView implements GLSurfaceView.Renderer {

    private static final String VERT_SRC =
            "uniform mat4 uMVP;\n" +
            "uniform mat4 uModel;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNormal;\n" +
            "attribute vec3 aColor;\n" +
            "attribute vec2 aUV;\n" +
            "varying vec3 vColor;\n" +
            "varying vec2 vUV;\n" +
            "varying float vFog;\n" +
            "varying float vShade;\n" +
            "void main() {\n" +
            "  vec4 wp = uModel * vec4(aPos, 1.0);\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "  vec3 wn = normalize(mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * aNormal);\n" +
            "  vec3 sunDir = normalize(vec3(0.45, 0.82, 0.35));\n" +
            "  float sun = max(dot(wn, sunDir), 0.0);\n" +
            "  float skyBounce = 0.50 + 0.22 * wn.y;\n" +
            "  vShade = clamp(skyBounce + sun * 0.48, 0.34, 1.22);\n" +
            "  vColor = aColor;\n" +
            "  vUV = aUV;\n" +
            "  float dist = length(gl_Position.xyz);\n" +
            "  vFog = clamp((dist - 36.0) / 68.0, 0.0, 0.82);\n" +
            "}\n";

    private static final String FRAG_SRC =
            "precision mediump float;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec4 uTint;\n" +
            "uniform float uUnlit;\n" +
            "uniform vec3 uFogCol;\n" +
            "varying vec3 vColor;\n" +
            "varying vec2 vUV;\n" +
            "varying float vFog;\n" +
            "varying float vShade;\n" +
            "void main() {\n" +
            "  vec4 tex = texture2D(uTex, vUV);\n" +
            "  float lit = mix(vShade, 1.0, uUnlit);\n" +
            "  vec3 col = tex.rgb * vColor * uTint.rgb * lit;\n" +
            "  col = mix(col, uFogCol, vFog * (1.0 - uUnlit * 0.65));\n" +
            "  gl_FragColor = vec4(col, tex.a * uTint.a);\n" +
            "}\n";

    private final GameState gs;
    private final HudView hud;

    private int prog;
    private int uMVP, uModel, uTex, uTint, uUnlit, uFogCol;
    private int aPos, aNormal, aColor, aUV;

    private final int[] texIds = new int[WorldBuilder.NUM_TEX];
    private WorldBuilder.WorldMeshes worldMeshes;

    // Sculpted Human Rig Meshes: index 0 = Player Hero (style -1), indices 1..4 = Squad Types 0..3
    private final MeshBuilder.Mesh[] torsoMeshes = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] headMeshes = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] upperArmMeshes = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] forearmHandMeshes = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] upperLegMeshes = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] lowerLegMeshes = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] vestOverlays = new MeshBuilder.Mesh[4];   // 1..3
    private final MeshBuilder.Mesh[] helmetOverlays = new MeshBuilder.Mesh[4]; // 1..3

    // Weapons (3P + 1P), Vehicles, Gloo Wall, Props & Pickups
    private final MeshBuilder.Mesh[] weapons3P = new MeshBuilder.Mesh[5];
    private final MeshBuilder.Mesh[] weapons1P = new MeshBuilder.Mesh[5];
    private MeshBuilder.Mesh jeepBody, pickupBody, vehicleWheel;
    private MeshBuilder.Mesh glooWallMesh, safeZoneMesh;
    private MeshBuilder.Mesh treeMesh, boulderMesh, crateMesh, barrelMesh;
    private MeshBuilder.Mesh medkitMesh, ammoMesh, glooOrbMesh;
    private MeshBuilder.Mesh muzzleMesh, cubeMesh;

    private final float[] projMat = new float[16];
    private final float[] viewMat = new float[16];
    private final float[] vpMat   = new float[16];
    private final float[] modelMat = new float[16];
    private final float[] mvpMat  = new float[16];
    private final float[] charRoot = new float[16];
    private final float[] torsoMat = new float[16];
    private final float[] gunLocal = new float[16];
    private final float[] gunWorld = new float[16];
    private final float[] ikBoneLocal = new float[16];
    private final float[] tmpMat  = new float[16];

    private int vpW = 1280, vpH = 720;
    private float currentFov = 68f;
    private long lastFrameNs = 0L;

    public GameView(Context ctx, GameState gs, HudView hud) {
        super(ctx);
        this.gs = gs;
        this.hud = hud;
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        setRenderer(this);
        setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        GLES20.glClearColor(0.44f, 0.71f, 0.96f, 1.0f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);

        prog = linkProgram(VERT_SRC, FRAG_SRC);
        uMVP    = GLES20.glGetUniformLocation(prog, "uMVP");
        uModel  = GLES20.glGetUniformLocation(prog, "uModel");
        uTex    = GLES20.glGetUniformLocation(prog, "uTex");
        uTint   = GLES20.glGetUniformLocation(prog, "uTint");
        uUnlit  = GLES20.glGetUniformLocation(prog, "uUnlit");
        uFogCol = GLES20.glGetUniformLocation(prog, "uFogCol");

        aPos    = GLES20.glGetAttribLocation(prog, "aPos");
        aNormal = GLES20.glGetAttribLocation(prog, "aNormal");
        aColor  = GLES20.glGetAttribLocation(prog, "aColor");
        aUV     = GLES20.glGetAttribLocation(prog, "aUV");

        // Build all 12 procedural textures (0=white + 1..11 world PBR-style textures)
        texIds[0]  = Textures.makeWhiteTex();
        texIds[1]  = Textures.makeStuccoWarmTex();
        texIds[2]  = Textures.makeStuccoBlueTex();
        texIds[3]  = Textures.makeFactorySteelTex();
        texIds[4]  = Textures.makeBrickVillaTex();
        texIds[5]  = Textures.makeWoodFloorTex();
        texIds[6]  = Textures.makeConcreteTex();
        texIds[7]  = Textures.makeContainerTex();
        texIds[8]  = Textures.makeGlooHexTex();
        texIds[9]  = Textures.makeGrassTex();
        texIds[10] = Textures.makeAsphaltTex();
        texIds[11] = Textures.makeRoofTileTex();

        // Build sculpted human rigs (index 0 = Player style -1, indices 1..4 = Enemy styles 0..3)
        for (int idx = 0; idx < 5; idx++) {
            int style = idx - 1;
            torsoMeshes[idx]       = MeshBuilder.buildHumanTorso(style);
            headMeshes[idx]        = MeshBuilder.buildHumanHead(style);
            upperArmMeshes[idx]    = MeshBuilder.buildUpperArmIK(style);
            forearmHandMeshes[idx] = MeshBuilder.buildForearmHandIK(style);
            upperLegMeshes[idx]    = MeshBuilder.buildUpperLeg(style);
            lowerLegMeshes[idx]    = MeshBuilder.buildLowerLegBoot(style);
        }
        for (int lv = 1; lv <= 3; lv++) {
            vestOverlays[lv]   = MeshBuilder.buildArmorVestOverlay(lv);
            helmetOverlays[lv] = MeshBuilder.buildHelmetOverlay(lv);
        }
        for (int w = 0; w < 5; w++) {
            weapons3P[w] = MeshBuilder.buildWeapon3P(w);
            weapons1P[w] = MeshBuilder.buildWeapon1P(w);
        }

        jeepBody     = MeshBuilder.buildJeepBody();
        pickupBody   = MeshBuilder.buildPickupBody();
        vehicleWheel = MeshBuilder.buildVehicleWheel();
        glooWallMesh = MeshBuilder.buildGlooWall();
        safeZoneMesh = MeshBuilder.buildSafeZoneCylinder();

        treeMesh    = MeshBuilder.buildTreeMesh();
        boulderMesh = MeshBuilder.buildBoulderMesh();
        crateMesh   = MeshBuilder.buildSupplyCrateMesh();
        barrelMesh  = MeshBuilder.buildBarrelMesh();

        medkitMesh  = MeshBuilder.buildMedkitPickup();
        ammoMesh    = MeshBuilder.buildAmmoPickup();
        glooOrbMesh = MeshBuilder.buildGlooOrbPickup();
        muzzleMesh  = MeshBuilder.buildMuzzleFlash();
        cubeMesh    = MeshBuilder.buildTracerCube();

        synchronized (gs) {
            worldMeshes = WorldBuilder.buildWorld(gs.map);
            gs.mapDirty = false;
        }
        lastFrameNs = System.nanoTime();
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        vpW = Math.max(1, width);
        vpH = Math.max(1, height);
        GLES20.glViewport(0, 0, vpW, vpH);
        updateProjection(68f);
    }

    private void updateProjection(float fovDeg) {
        currentFov = fovDeg;
        float aspect = vpW / (float) vpH;
        Matrix.perspectiveM(projMat, 0, fovDeg, aspect, 0.10f, 125.0f);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        long now = System.nanoTime();
        float dt = (now - lastFrameNs) * 1e-9f;
        lastFrameNs = now;
        if (dt < 0f || dt > 0.1f) dt = 0.016f;

        gs.update(dt);

        synchronized (gs) {
            if (gs.mapDirty) {
                worldMeshes = WorldBuilder.buildWorld(gs.map);
                gs.mapDirty = false;
            }
            renderScene();
        }

        if (hud != null) {
            hud.postInvalidate();
        }
    }

    private void renderScene() {
        GLES20.glClearColor(0.45f, 0.72f, 0.96f, 1.0f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glUseProgram(prog);
        GLES20.glUniform1i(uTex, 0);
        GLES20.glUniform3f(uFogCol, 0.62f, 0.80f, 0.96f);

        boolean inLobby = (gs.screen == GameState.SCREEN_LOBBY || gs.screen == GameState.SCREEN_HOWTO);

        // Dynamic FOV for Sprint / TPP / 2x Red-Dot / 4x AWM Sniper Scope!
        float targetFov = 68f;
        if (inLobby) {
            targetFov = 50f;
        } else if (gs.drivingVehicle != null) {
            targetFov = 72f + Math.min(8f, Math.abs(gs.drivingVehicle.speed) * 0.5f);
        } else {
            float adsFov = GameState.SCOPE_FOV[gs.currentWeapon];
            targetFov = 68f + (adsFov - 68f) * gs.scopeBlend + (gs.isSprinting ? 4f : 0f);
        }
        if (Math.abs(targetFov - currentFov) > 0.08f) {
            updateProjection(currentFov + (targetFov - currentFov) * 0.25f);
        }

        // Compute Camera (Lobby 3D Showcase vs Vehicle Chase vs Over-the-Shoulder TPP vs FPP!)
        boolean drawPlayerBody = true;
        if (inLobby) {
            // Free Fire Style 3D Lobby Showcase: Hero standing in sunlit town with 4x4 Jeep behind!
            float cx = gs.map.playerX, cz = gs.map.playerZ;
            float sway = (float) Math.sin(gs.clock * 0.7f) * 0.18f;
            float camX = cx + 0.55f + sway;
            float camY = 1.32f;
            float camZ = cz - 2.65f;
            Matrix.setLookAtM(viewMat, 0, camX, camY, camZ, cx - 0.35f, 1.05f, cz + 0.4f, 0f, 1f, 0f);
        } else if (gs.drivingVehicle != null) {
            // Smooth 3rd-Person Vehicle Chase Camera!
            GameState.Vehicle v = gs.drivingVehicle;
            float fx = (float) Math.sin(gs.yaw), fz = (float) Math.cos(gs.yaw);
            float back = 5.4f;
            float wallT = gs.raycastWorld3D(v.x, v.y + 1.6f, v.z, -fx, 0.22f, -fz, back, null);
            float d = Math.max(1.8f, Math.min(back, wallT - 0.35f));
            float camX = v.x - fx * d;
            float camY = v.y + 2.25f;
            float camZ = v.z - fz * d;
            Matrix.setLookAtM(viewMat, 0, camX, camY, camZ, v.x + fx * 4f, v.y + 1.0f, v.z + fz * 4f, 0f, 1f, 0f);
            drawPlayerBody = false;
        } else {
            float eyeY = gs.getPlayerEyeY();
            float fx = (float) (Math.cos(gs.pitch) * Math.sin(gs.yaw));
            float fy = (float) Math.sin(gs.pitch);
            float fz = (float) (Math.cos(gs.pitch) * Math.cos(gs.yaw));
            float rx = (float) Math.cos(gs.yaw), rz = -(float) Math.sin(gs.yaw);

            float shakeX = (float) Math.sin(gs.clock * 46f) * gs.screenShake * 0.04f;
            float shakeY = (float) Math.cos(gs.clock * 53f) * gs.screenShake * 0.04f;

            // When 4x Sniper Scope is zoomed in, switch cleanly to scope lens view!
            boolean sniperZoomed = (gs.currentWeapon == GameState.W_AWM && gs.scopeBlend > 0.55f);
            float effTpp = sniperZoomed ? 0f : gs.tppBlend;

            if (effTpp > 0.05f) {
                // Authentic Free Fire Over-Right-Shoulder TPP Spring-Arm Camera!
                float shoulderOff = (0.50f - gs.scopeBlend * 0.14f) * effTpp;
                float backDist = (2.55f - gs.scopeBlend * 1.05f) * effTpp;
                float pivX = gs.posX + rx * shoulderOff;
                float pivY = eyeY + 0.12f * effTpp + shakeY;
                float pivZ = gs.posZ + rz * shoulderOff;

                // Spring-arm wall collision check so camera NEVER clips behind walls!
                float cDirX = -fx, cDirY = -fy + 0.08f, cDirZ = -fz;
                float len = (float) Math.sqrt(cDirX * cDirX + cDirY * cDirY + cDirZ * cDirZ);
                cDirX /= len; cDirY /= len; cDirZ /= len;
                float hitT = gs.raycastWorld3D(pivX, pivY, pivZ, cDirX, cDirY, cDirZ, backDist + 0.3f, null);
                float safeDist = Math.max(0.25f, Math.min(backDist, hitT - 0.25f));

                float camX = pivX + cDirX * safeDist + shakeX;
                float camY = pivY + cDirY * safeDist;
                float camZ = pivZ + cDirZ * safeDist;
                float aimX = gs.posX + fx * 28f;
                float aimY = eyeY + fy * 28f;
                float aimZ = gs.posZ + fz * 28f;
                Matrix.setLookAtM(viewMat, 0, camX, camY, camZ, aimX, aimY, aimZ, 0f, 1f, 0f);
                drawPlayerBody = (safeDist > 0.55f);
            } else {
                // Crisp 1st-Person View (FPP / Sniper Scope)
                float bobY = (float) Math.abs(Math.sin(gs.walkBobPhase)) * 0.032f * gs.walkBobAmp;
                float camX = gs.posX + shakeX;
                float camY = eyeY - bobY + shakeY;
                float camZ = gs.posZ;
                Matrix.setLookAtM(viewMat, 0, camX, camY, camZ, camX + fx, camY + fy, camZ + fz, 0f, 1f, 0f);
                drawPlayerBody = false;
            }
        }
        Matrix.multiplyMM(vpMat, 0, projMat, 0, viewMat, 0);

        // 1. Render Open-World Terrain, Roads, Multi-Story Houses, Stairs & Mountain Horizon!
        if (worldMeshes != null) {
            Matrix.setIdentityM(modelMat, 0);
            drawMesh(worldMeshes.skyHorizon, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.85f);
            for (int t = 1; t < WorldBuilder.NUM_TEX; t++) {
                if (worldMeshes.byTex[t] != null) {
                    drawMesh(worldMeshes.byTex[t], texIds[t], modelMat, 1f, 1f, 1f, 1f, 0f);
                }
            }
        }

        // 2. Render Outdoor Trees, Boulders, Supply Crates & Fuel Barrels
        for (int i = 0; i < gs.map.props.size(); i++) {
            Level.EnvProp pr = gs.map.props.get(i);
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, pr.x, pr.y, pr.z);
            if (pr.type == 0) drawMesh(treeMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0f);
            else if (pr.type == 1) drawMesh(boulderMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0f);
            else if (pr.type == 2) drawMesh(crateMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0f);
            else drawMesh(barrelMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0f);
        }

        // 3. Render Lobby Showcase Hero + Parked 4x4 Jeep OR Active Match Entities!
        if (inLobby) {
            // Parked 4x4 Jeep angled behind hero in the sunlit lobby!
            drawVehicle3D(0, gs.map.playerX + 1.55f, 0f, gs.map.playerZ + 2.4f, -0.58f, 0f, 0.25f);
            drawCharacterWithIK(0, gs.map.playerX - 0.15f, 0f, gs.map.playerZ - 0.2f,
                    (float) Math.PI + 0.18f, 0.04f, 0f, 0f, gs.clock * 1.4f, true,
                    GameState.W_SCAR, 2, 0, 0f, false, false, 0f);
            return;
        }

        // 4. Render 3D Driveable Vehicles (4x4 Jeep & Monster Pickup!)
        for (int i = 0; i < gs.vehicles.size(); i++) {
            GameState.Vehicle v = gs.vehicles.get(i);
            drawVehicle3D(v.type, v.x, v.y, v.z, v.yaw, v.wheelSpin, v.steer);
        }

        // 5. Render Loot Pickups (Medkits, Ammo, Weapons, Gloo Orbs, Vests & Helmets!)
        for (int i = 0; i < gs.pickups.size(); i++) {
            GameState.Pickup p = gs.pickups.get(i);
            if (!p.active) continue;
            float bob = (float) Math.sin(p.spin * 2.1f) * 0.07f;
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, p.x, p.y + 0.08f + bob, p.z);
            Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(p.spin), 0f, 1f, 0f);
            switch (p.type) {
                case Level.PK_MEDKIT:  drawMesh(medkitMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.25f); break;
                case Level.PK_AMMO:    drawMesh(ammoMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.25f); break;
                case Level.PK_GLOO:    drawMesh(glooOrbMesh, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.45f); break;
                case Level.PK_VEST:
                    Matrix.translateM(modelMat, 0, 0f, -0.05f, 0f);
                    drawMesh(vestOverlays[2], texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.25f);
                    break;
                case Level.PK_HELMET:
                    Matrix.translateM(modelMat, 0, 0f, -0.58f, 0f);
                    drawMesh(helmetOverlays[3], texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.25f);
                    break;
                default: {
                    int w = (p.type == Level.PK_SHOTGUN) ? GameState.W_SHOTGUN
                          : (p.type == Level.PK_MP40 ? GameState.W_MP40
                          : (p.type == Level.PK_SCAR ? GameState.W_SCAR : GameState.W_AWM));
                    Matrix.translateM(modelMat, 0, 0f, 0.18f, -0.18f);
                    Matrix.scaleM(modelMat, 0, 1.3f, 1.3f, 1.3f);
                    drawMesh(weapons3P[w], texIds[0], modelMat, 1f, 1f, 1f, 1f, 0.25f);
                    break;
                }
            }
        }

        // 6. Render Deployed Curved 3D Gloo Wall Shields!
        for (int i = 0; i < gs.glooWalls.size(); i++) {
            GameState.GlooWall gw = gs.glooWalls.get(i);
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, gw.x, gw.y, gw.z);
            Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(gw.yaw), 0f, 1f, 0f);
            Matrix.scaleM(modelMat, 0, 1f, gw.deployScale, 1f);
            float fl = gw.hitFlash > 0f ? 1.45f : 1.0f;
            drawMesh(glooWallMesh, texIds[8], modelMat, fl, fl, 1.1f, 1f, 0.35f);
        }

        // 7. Render Player Hero in 3rd-Person View (with equipped Vest, Helmet & 2-Bone IK Gun Grip!)
        if (drawPlayerBody) {
            drawCharacterWithIK(0, gs.posX, gs.posY, gs.posZ,
                    gs.yaw, gs.pitch, gs.playerSpeedBlend, gs.crouchBlend,
                    gs.playerAnimPhase, gs.onGround,
                    gs.currentWeapon, gs.vestLevel, gs.helmetLevel,
                    gs.weaponRecoil, gs.muzzleTimer > 0f, false, 0f);
        }

        // 8. Render All AI Squad Fighters (Smooth Velocity Gait + Exact 2-Handed Weapon IK!)
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            drawCharacterWithIK(e.type + 1, e.x, e.visualY, e.z,
                    e.yaw, e.aimPitch, e.speedBlend, e.crouchBlend,
                    e.animPhase, true,
                    e.weaponType, (e.type >= 2 ? 1 : 0), 0,
                    e.recoilKick, e.muzzleFlash > 0f, e.hurtFlash > 0f,
                    e.alive ? 0f : e.deathAnim);
        }

        // 9. Render Translucent 3D Battle Royale Safe Zone Energy Wall + Tracers + Particles!
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);

        if (gs.gameMode == Level.MODE_CLASSIC_BR) {
            GLES20.glDepthMask(false);
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, gs.zoneCenterX, 0f, gs.zoneCenterZ);
            Matrix.scaleM(modelMat, 0, gs.zoneRadius, 1f, gs.zoneRadius);
            drawMesh(safeZoneMesh, texIds[8], modelMat, 0.30f, 0.78f, 1.0f, 0.28f, 0.90f);
            GLES20.glDepthMask(true);
        }

        for (int i = 0; i < gs.tracers.size(); i++) {
            drawTracer(gs.tracers.get(i));
        }
        for (int i = 0; i < gs.particles.size(); i++) {
            GameState.Particle pt = gs.particles.get(i);
            float a = Math.max(0f, pt.life / pt.maxLife);
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, pt.x, pt.y, pt.z);
            Matrix.scaleM(modelMat, 0, pt.size, pt.size, pt.size);
            drawMesh(cubeMesh, texIds[0], modelMat, pt.r, pt.g, pt.b, a, 1f);
        }
        GLES20.glDisable(GLES20.GL_BLEND);

        // 10. If in 1st-Person Mode (and not zoomed into 4x AWM Sniper Scope), render crisp 1P Viewmodel!
        boolean sniperLens = (gs.currentWeapon == GameState.W_AWM && gs.scopeBlend > 0.55f);
        if (!drawPlayerBody && gs.drivingVehicle == null && !sniperLens) {
            drawFirstPersonWeapon();
        }
    }

    // ================================================================ 3D VEHICLE RENDERER
    private void drawVehicle3D(int vType, float x, float y, float z, float yaw, float wheelSpin, float steer) {
        Matrix.setIdentityM(charRoot, 0);
        Matrix.translateM(charRoot, 0, x, y, z);
        Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(yaw), 0f, 1f, 0f);
        drawMesh(vType == 0 ? jeepBody : pickupBody, texIds[0], charRoot, 1f, 1f, 1f, 1f, 0f);

        float wx = (vType == 0) ? 0.88f : 0.92f;
        float wzF = (vType == 0) ? 1.12f : 1.24f;
        float wzR = (vType == 0) ? -1.10f : -1.22f;
        float[][] wPos = {{-wx, 0.40f, wzF, 1f}, {wx, 0.40f, wzF, 1f}, {-wx, 0.40f, wzR, 0f}, {wx, 0.40f, wzR, 0f}};
        float spinDeg = (float) Math.toDegrees(wheelSpin);
        float steerDeg = -steer * 26f;

        for (int i = 0; i < 4; i++) {
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, wPos[i][0], wPos[i][1], wPos[i][2]);
            if (wPos[i][3] > 0.5f) Matrix.rotateM(tmpMat, 0, steerDeg, 0f, 1f, 0f);
            Matrix.rotateM(tmpMat, 0, spinDeg, 1f, 0f, 0f);
            Matrix.multiplyMM(modelMat, 0, charRoot, 0, tmpMat, 0);
            drawMesh(vehicleWheel, texIds[0], modelMat, 1f, 1f, 1f, 1f, 0f);
        }
    }

    // ================================================================ ARTICULATED HUMAN + EXACT 2-BONE ARM IK!
    private void drawCharacterWithIK(
            int rigIdx, float x, float y, float z,
            float yawRad, float pitchRad, float speedBlend, float crouch,
            float phase, boolean grounded,
            int weaponType, int vestLv, int helmetLv,
            float recoil, boolean muzzleOn, boolean hurtFlash, float deathAnim) {

        float tr = hurtFlash ? 1.45f : 1.0f;
        float tg = hurtFlash ? 0.58f : 1.0f;
        float tb = hurtFlash ? 0.58f : 1.0f;

        float gait = Math.min(1f, speedBlend);
        float sinP = (float) Math.sin(phase);
        float cosP = (float) Math.cos(phase);
        float breathe = (float) Math.sin(phase * 0.65f) * 0.008f;

        // Hip height lowers smoothly when crouching (0.90m -> 0.58m) + natural running bounce!
        float bounce = grounded ? Math.abs(sinP) * 0.042f * gait : 0.04f;
        float hipY = 0.90f - crouch * 0.30f + bounce + breathe;

        Matrix.setIdentityM(charRoot, 0);
        Matrix.translateM(charRoot, 0, x, y, z);
        Matrix.rotateM(charRoot, 0, (float) Math.toDegrees(yawRad), 0f, 1f, 0f);
        if (deathAnim > 0f) {
            Matrix.translateM(charRoot, 0, 0f, 0.12f * deathAnim, 0f);
            Matrix.rotateM(charRoot, 0, -88f * deathAnim, 1f, 0f, 0f);
        }

        // ---- 1. Articulated Thighs, Knees, Calves & Sneakers (smooth crouch + sprint + jump!) ----
        float strideDeg = 38f * gait * (1f - crouch * 0.35f);
        float crouchThigh = -52f * crouch;
        float crouchKnee  =  82f * crouch;

        float lThighAng, lKneeAng, rThighAng, rKneeAng;
        if (!grounded) {
            // Athletic tucked mid-air jump pose!
            lThighAng = -34f; lKneeAng = 56f;
            rThighAng = -18f; rKneeAng = 42f;
        } else {
            lThighAng = crouchThigh + sinP * strideDeg;
            rThighAng = crouchThigh - sinP * strideDeg;
            lKneeAng  = crouchKnee + Math.max(0f, -cosP) * 46f * gait;
            rKneeAng  = crouchKnee + Math.max(0f,  cosP) * 46f * gait;
        }
        drawArticulatedLeg(rigIdx, -0.095f, hipY, lThighAng, lKneeAng, tr, tg, tb);
        drawArticulatedLeg(rigIdx,  0.095f, hipY, rThighAng, rKneeAng, tr, tg, tb);

        // ---- 2. Torso + Armor Vest + Head + Helmet ----
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, 0f, hipY, 0f);
        // Natural athletic forward lean when sprinting or crouching + subtle pelvis counter-twist!
        float torsoLean = 11f * gait + 18f * crouch - recoil * 4.5f;
        Matrix.rotateM(tmpMat, 0, torsoLean, 1f, 0f, 0f);
        Matrix.rotateM(tmpMat, 0, -sinP * 6.5f * gait, 0f, 1f, 0f);
        Matrix.multiplyMM(torsoMat, 0, charRoot, 0, tmpMat, 0);

        drawMesh(torsoMeshes[rigIdx], texIds[0], torsoMat, tr, tg, tb, 1f, 0f);
        if (vestLv >= 1 && vestLv <= 3) {
            drawMesh(vestOverlays[vestLv], texIds[0], torsoMat, tr, tg, tb, 1f, 0f);
        }

        // Stabilized Head looking along aim pitch!
        float headPitchDeg = clamp(- (float) Math.toDegrees(pitchRad) * 0.65f - torsoLean * 0.75f, -35f, 35f);
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, 0f, 0.56f, 0f);
        Matrix.rotateM(tmpMat, 0, headPitchDeg, 1f, 0f, 0f);
        Matrix.rotateM(tmpMat, 0, sinP * 5.0f * gait, 0f, 1f, 0f);
        Matrix.translateM(tmpMat, 0, 0f, -0.56f, 0f);
        Matrix.multiplyMM(modelMat, 0, torsoMat, 0, tmpMat, 0);
        drawMesh(headMeshes[rigIdx], texIds[0], modelMat, tr, tg, tb, 1f, 0f);
        if (helmetLv >= 1 && helmetLv <= 3) {
            drawMesh(helmetOverlays[helmetLv], texIds[0], modelMat, tr, tg, tb, 1f, 0f);
        }

        // ---- 3. 3D Weapon Mounted in Shoulder Pocket + EXACT 2-BONE ANALYTIC ARM IK! ----
        // Compute gun transform in Torso Space:
        // Stock tucked right into right shoulder pocket (0.125, 0.41, 0.08),
        // pitched along vertical aim & angled slightly across chest (-6 deg) for natural two-hand reach!
        float aimDeg = clamp(-(float) Math.toDegrees(pitchRad) - torsoLean * 0.65f, -42f, 42f);
        float carryBob = sinP * 0.015f * gait;
        float kickBack = recoil * 0.045f;

        Matrix.setIdentityM(gunLocal, 0);
        Matrix.translateM(gunLocal, 0, 0.115f, 0.405f + carryBob, 0.085f - kickBack);
        Matrix.rotateM(gunLocal, 0, aimDeg - recoil * 6f, 1f, 0f, 0f);
        Matrix.rotateM(gunLocal, 0, -7.5f, 0f, 1f, 0f);

        Matrix.multiplyMM(gunWorld, 0, torsoMat, 0, gunLocal, 0);
        int wIdx = (weaponType >= 0 && weaponType < 5) ? weaponType : GameState.W_SCAR;
        drawMesh(weapons3P[wIdx], texIds[0], gunWorld, tr, tg, tb, 1f, 0f);

        if (muzzleOn && deathAnim <= 0f) {
            float muzZ = (wIdx == GameState.W_AWM) ? 0.88f : (wIdx == GameState.W_USP ? 0.31f : 0.68f);
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, 0f, 0.018f, muzZ);
            Matrix.multiplyMM(modelMat, 0, gunWorld, 0, tmpMat, 0);
            drawMesh(muzzleMesh, texIds[0], modelMat, 1f, 0.94f, 0.55f, 1f, 1f);
        }

        // Transform the EXACT Pistol Grip (0, -0.058, 0.10) & Forend Grip (0, -0.015, 0.34) into Torso Space!
        float[] rGrip = transformPoint(gunLocal, 0f, -0.058f, 0.10f);
        float foreZ = (wIdx == GameState.W_USP) ? 0.13f : 0.34f; // pistol two-hand cup grip vs rifle handguard!
        float[] lGrip = transformPoint(gunLocal, (wIdx == GameState.W_USP ? -0.02f : 0f), -0.018f, foreZ);

        // Solve & Render Right Arm IK (Shoulder +0.19, 0.455, 0.00 -> Pistol Grip)
        drawArmIK(rigIdx, 0.190f, 0.455f, 0.005f, rGrip[0], rGrip[1], rGrip[2],
                  0.34f, 0.16f, -0.06f, tr, tg, tb);
        // Solve & Render Left Arm IK (Shoulder -0.19, 0.455, 0.00 -> Forend Handguard!)
        drawArmIK(rigIdx, -0.190f, 0.455f, 0.005f, lGrip[0], lGrip[1], lGrip[2],
                  -0.34f, 0.14f, 0.06f, tr, tg, tb);
    }

    private void drawArticulatedLeg(int rigIdx, float hipX, float hipY,
                                    float thighDeg, float kneeDeg,
                                    float tr, float tg, float tb) {
        // Upper thigh (hip 0 -> knee -0.44m)
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, hipX, hipY, 0f);
        Matrix.rotateM(tmpMat, 0, thighDeg, 1f, 0f, 0f);
        Matrix.multiplyMM(ikBoneLocal, 0, charRoot, 0, tmpMat, 0);
        drawMesh(upperLegMeshes[rigIdx], texIds[0], ikBoneLocal, tr, tg, tb, 1f, 0f);

        // Lower calf + high-top tactical sneaker (pivots cleanly at knee y=-0.44m!)
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, 0f, -0.44f, 0f);
        Matrix.rotateM(tmpMat, 0, kneeDeg, 1f, 0f, 0f);
        Matrix.multiplyMM(modelMat, 0, ikBoneLocal, 0, tmpMat, 0);
        drawMesh(lowerLegMeshes[rigIdx], texIds[0], modelMat, tr, tg, tb, 1f, 0f);
    }

    /**
     * Exact 2-Bone Analytic Arm Inverse Kinematics Solver!
     * Connects Shoulder S=(sx,sy,sz) -> Elbow E -> Gloved Palm Target H=(hx,hy,hz) in Torso Space.
     * UpperArm bone = 0.26m along +Z; Forearm+Palm bone = 0.25m along +Z.
     */
    private void drawArmIK(int rigIdx,
                           float sx, float sy, float sz,
                           float hx, float hy, float hz,
                           float poleX, float poleY, float poleZ,
                           float tr, float tg, float tb) {
        final float L1 = 0.26f, L2 = 0.25f;
        float dx = hx - sx, dy = hy - sy, dz = hz - sz;
        float rawDist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (rawDist < 0.001f) rawDist = 0.001f;
        float ux = dx / rawDist, uy = dy / rawDist, uz = dz / rawDist;

        float d = clamp(rawDist, 0.08f, L1 + L2 - 0.003f);
        float px = poleX - sx, py = poleY - sy, pz = poleZ - sz;
        float proj = px * ux + py * uy + pz * uz;
        float vx = px - proj * ux, vy = py - proj * uy, vz = pz - proj * uz;
        float vLen = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (vLen < 1e-4f) { vx = 0f; vy = -1f; vz = 0f; vLen = 1f; }
        vx /= vLen; vy /= vLen; vz /= vLen;

        // Law of Cosines for exact elbow angle!
        float cosA = clamp((L1 * L1 + d * d - L2 * L2) / (2f * L1 * d), -1f, 1f);
        float sinA = (float) Math.sqrt(Math.max(0f, 1f - cosA * cosA));

        float ex = sx + ux * (L1 * cosA) + vx * (L1 * sinA);
        float ey = sy + uy * (L1 * cosA) + vy * (L1 * sinA);
        float ez = sz + uz * (L1 * cosA) + vz * (L1 * sinA);

        // Render Upper Arm: S -> E
        buildAimAlongZMatrix(ikBoneLocal, sx, sy, sz, ex, ey, ez);
        Matrix.multiplyMM(modelMat, 0, torsoMat, 0, ikBoneLocal, 0);
        drawMesh(upperArmMeshes[rigIdx], texIds[0], modelMat, tr, tg, tb, 1f, 0f);

        // Render Forearm + Gloved Hand: E -> H (palm lands right on target grip!)
        float endX = sx + ux * d, endY = sy + uy * d, endZ = sz + uz * d;
        buildAimAlongZMatrix(ikBoneLocal, ex, ey, ez, endX, endY, endZ);
        Matrix.multiplyMM(modelMat, 0, torsoMat, 0, ikBoneLocal, 0);
        drawMesh(forearmHandMeshes[rigIdx], texIds[0], modelMat, tr, tg, tb, 1f, 0f);
    }

    /** Builds a rigid 4x4 column-major transform at (ox,oy,oz) whose +Z axis points at (tx,ty,tz). */
    private static void buildAimAlongZMatrix(float[] m, float ox, float oy, float oz, float tx, float ty, float tz) {
        float zx = tx - ox, zy = ty - oy, zz = tz - oz;
        float zl = (float) Math.sqrt(zx * zx + zy * zy + zz * zz);
        if (zl < 1e-5f) { zx = 0f; zy = 0f; zz = 1f; zl = 1f; }
        zx /= zl; zy /= zl; zz /= zl;

        // Up hint (0, 1, 0), fallback (1, 0, 0) if nearly vertical
        float upX = 0f, upY = 1f, upZ = 0f;
        if (Math.abs(zy) > 0.94f) { upX = 1f; upY = 0f; upZ = 0f; }

        // xAxis = normalize(cross(up, zAxis))
        float xx = upY * zz - upZ * zy;
        float xy = upZ * zx - upX * zz;
        float xz = upX * zy - upY * zx;
        float xl = (float) Math.sqrt(xx * xx + xy * xy + xz * xz);
        xx /= xl; xy /= xl; xz /= xl;

        // yAxis = cross(zAxis, xAxis)
        float yx = zy * xz - zz * xy;
        float yy = zz * xx - zx * xz;
        float yz = zx * xy - zy * xx;

        m[0] = xx; m[1] = xy; m[2]  = xz; m[3]  = 0f;
        m[4] = yx; m[5] = yy; m[6]  = yz; m[7]  = 0f;
        m[8] = zx; m[9] = zy; m[10] = zz; m[11] = 0f;
        m[12] = ox; m[13] = oy; m[14] = oz; m[15] = 1f;
    }

    private static float[] transformPoint(float[] m, float x, float y, float z) {
        return new float[]{
            m[0] * x + m[4] * y + m[8]  * z + m[12],
            m[1] * x + m[5] * y + m[9]  * z + m[13],
            m[2] * x + m[6] * y + m[10] * z + m[14]
        };
    }

    private void drawTracer(GameState.Tracer t) {
        float dx = t.x1 - t.x0, dy = t.y1 - t.y0, dz = t.z1 - t.z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 0.05f) return;
        float mx = (t.x0 + t.x1) * 0.5f, my = (t.y0 + t.y1) * 0.5f, mz = (t.z0 + t.z1) * 0.5f;
        buildAimAlongZMatrix(ikBoneLocal, mx - dx * 0.5f, my - dy * 0.5f, mz - dz * 0.5f, t.x1, t.y1, t.z1);
        Matrix.setIdentityM(tmpMat, 0);
        Matrix.translateM(tmpMat, 0, 0f, 0f, len * 0.5f);
        Matrix.scaleM(tmpMat, 0, 0.022f, 0.022f, len);
        Matrix.multiplyMM(modelMat, 0, ikBoneLocal, 0, tmpMat, 0);
        drawMesh(cubeMesh, texIds[0], modelMat, t.r, t.g, t.b, t.life / t.maxLife, 1f);
    }

    private void drawFirstPersonWeapon() {
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
        Matrix.setIdentityM(viewMat, 0);

        float swayX = (float) Math.sin(gs.walkBobPhase) * 0.012f * gs.walkBobAmp;
        float swayY = -(float) Math.abs(Math.cos(gs.walkBobPhase)) * 0.012f * gs.walkBobAmp;
        float adsX = 0.24f * (1f - gs.scopeBlend);
        float adsY = -0.23f + 0.095f * gs.scopeBlend + swayY - (gs.reloading ? 0.14f : 0f);
        float adsZ = -0.44f + gs.weaponRecoil * 0.065f;

        Matrix.setIdentityM(modelMat, 0);
        Matrix.translateM(modelMat, 0, adsX + swayX, adsY, adsZ);
        Matrix.rotateM(modelMat, 0, gs.weaponRecoil * 9f - (gs.reloading ? 28f : 0f), 1f, 0f, 0f);
        Matrix.multiplyMM(mvpMat, 0, projMat, 0, modelMat, 0);
        drawMeshDirect(weapons1P[gs.currentWeapon], texIds[0], mvpMat, modelMat, 1f, 1f, 1f, 1f, 0.15f);

        if (gs.muzzleTimer > 0f) {
            Matrix.setIdentityM(tmpMat, 0);
            Matrix.translateM(tmpMat, 0, adsX, adsY + 0.02f, adsZ - 0.56f);
            Matrix.multiplyMM(mvpMat, 0, projMat, 0, tmpMat, 0);
            drawMeshDirect(muzzleMesh, texIds[0], mvpMat, tmpMat, 1f, 0.94f, 0.55f, 1f, 1f);
        }
    }

    private void drawMesh(MeshBuilder.Mesh mesh, int texId, float[] mMat,
                          float r, float g, float b, float a, float unlit) {
        if (mesh == null || mesh.vertexCount <= 0) return;
        Matrix.multiplyMM(mvpMat, 0, vpMat, 0, mMat, 0);
        drawMeshDirect(mesh, texId, mvpMat, mMat, r, g, b, a, unlit);
    }

    private void drawMeshDirect(MeshBuilder.Mesh mesh, int texId, float[] mvp, float[] mMat,
                                float r, float g, float b, float a, float unlit) {
        if (mesh == null || mesh.vertexCount <= 0) return;
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);

        GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(uModel, 1, false, mMat, 0);
        GLES20.glUniform4f(uTint, r, g, b, a);
        GLES20.glUniform1f(uUnlit, unlit);

        mesh.buffer.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, MeshBuilder.STRIDE_BYTES, mesh.buffer);

        mesh.buffer.position(3);
        GLES20.glEnableVertexAttribArray(aNormal);
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, MeshBuilder.STRIDE_BYTES, mesh.buffer);

        mesh.buffer.position(6);
        GLES20.glEnableVertexAttribArray(aColor);
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, MeshBuilder.STRIDE_BYTES, mesh.buffer);

        mesh.buffer.position(9);
        GLES20.glEnableVertexAttribArray(aUV);
        GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_FLOAT, false, MeshBuilder.STRIDE_BYTES, mesh.buffer);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static int compileShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    private static int linkProgram(String vs, String fs) {
        int v = compileShader(GLES20.GL_VERTEX_SHADER, vs);
        int f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        return p;
    }
}
