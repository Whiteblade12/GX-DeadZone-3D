package com.godex.gxfps;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * True 3D OpenGL ES 2.0 Renderer for GX Dead Zone v3.0.
 * Uses hardware GPU VBOs, trilinear 256x256 mipmapped materials, baked vertex AO,
 * Blinn-Phong specular + 4 dynamic point lights, 12-joint sculpted 3D humans,
 * depth-separated 3D first-person firearms, and a live 3D Lobby showcase.
 */
public class GameView extends GLSurfaceView implements GLSurfaceView.Renderer {

    private final GameState gs;
    private int width = 1280, height = 720;
    private long lastTime;
    private boolean glReady;

    // Matrices & hierarchical matrix stack
    private final float[] proj = new float[16];
    private final float[] vmProj = new float[16];
    private final float[] view = new float[16];
    private final float[] vp = new float[16];
    private final float[] mvp = new float[16];

    private static final int STACK_MAX = 16;
    private final float[][] stack = new float[STACK_MAX][16];
    private int sp = 0;

    // Textures: 1..8 walls, 9..11 floors[0..2], 12 ceil, 13 trim
    private final int[] texIds = new int[14];

    // Geometry & GPU VBOs
    private WorldBuilder.BuiltWorld world;
    private final int[] worldVbos = new int[12];
    private int skyVbo = 0;
    private int builtMapIndex = -1;
    private MeshBuilder.Models models;
    private FloatBuffer lineBuf;

    // Active dynamic point lights (4 slots: x,y,z,invRadius and r,g,b)
    private final float[] plPos = new float[16];
    private final float[] plCol = new float[12];

    // Shader 1: Skybox
    private int skyProg, sPos, sMVP, sSkyTop, sSkyHor, sSunDir, sSunCol;

    // Shader 2: Lit Textured World
    private int worldProg;
    private int wPos, wUv, wNorm, wAo, wMVP, wTex, wCam, wSunDir, wSunCol, wSkyTop, wSkyHor, wPLPos, wPLCol;

    // Shader 3: Lit Smooth 3D Mesh (Humans, Weapons, Props, Pickups)
    private int meshProg;
    private int mPos, mNorm, mCol, mMVP, mModel, mTint, mCam, mSunDir, mSunCol, mSkyTop, mSkyHor, mPLPos, mPLCol, mFogAmt;

    // Shader 4: Translucent / Emissive VFX (Shadows, Muzzle Flash, Tracers)
    private int fxProg;
    private int fPos, fAlpha, fMVP, fColor;

    public GameView(Context context, GameState gs) {
        super(context);
        this.gs = gs;
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        setRenderer(this);
        setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        Matrix.setIdentityM(stack[0], 0);
    }

    // ================================================================ GLSL SHADERS
    private static final String SKY_VS =
            "attribute vec3 aPos;\n" +
            "uniform mat4 uMVP;\n" +
            "varying vec3 vDir;\n" +
            "void main() {\n" +
            "  vDir = aPos;\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String SKY_FS =
            "precision mediump float;\n" +
            "varying vec3 vDir;\n" +
            "uniform vec3 uSkyTop;\n" +
            "uniform vec3 uSkyHor;\n" +
            "uniform vec3 uSunDir;\n" +
            "uniform vec3 uSunCol;\n" +
            "void main() {\n" +
            "  vec3 d = normalize(vDir);\n" +
            "  float h = clamp(d.y * 1.35, 0.0001, 1.0);\n" +
            "  vec3 col = mix(uSkyHor, uSkyTop, pow(h, 0.65));\n" +
            "  float band = exp(-abs(d.y) * 7.0);\n" +
            "  col += uSkyHor * band * 0.35;\n" +
            "  float sunDot = max(dot(d, normalize(uSunDir)), 0.0001);\n" +
            "  col += uSunCol * pow(sunDot, 16.0) * 0.35;\n" +
            "  col += vec3(1.0, 0.97, 0.90) * smoothstep(0.9965, 0.9988, sunDot) * 0.95;\n" +
            "  if (d.y > 0.15) {\n" +
            "    vec2 st = floor(d.xz / (d.y + 0.35) * 95.0);\n" +
            "    float n = fract(sin(dot(st, vec2(12.9898, 78.233))) * 43758.5453);\n" +
            "    if (n > 0.993) col += vec3(0.55) * (d.y - 0.15);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(col, 1.0);\n" +
            "}\n";

    private static final String WORLD_VS =
            "attribute vec3 aPos;\n" +
            "attribute vec2 aUv;\n" +
            "attribute vec3 aNorm;\n" +
            "attribute float aAo;\n" +
            "uniform mat4 uMVP;\n" +
            "varying vec2 vUv;\n" +
            "varying vec3 vNorm;\n" +
            "varying vec3 vWorld;\n" +
            "varying float vAo;\n" +
            "void main() {\n" +
            "  vUv = aUv;\n" +
            "  vNorm = aNorm;\n" +
            "  vWorld = aPos;\n" +
            "  vAo = aAo;\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String WORLD_FS =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "varying vec3 vNorm;\n" +
            "varying vec3 vWorld;\n" +
            "varying float vAo;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform vec3 uCamPos;\n" +
            "uniform vec3 uSunDir;\n" +
            "uniform vec3 uSunCol;\n" +
            "uniform vec3 uSkyTop;\n" +
            "uniform vec3 uSkyHor;\n" +
            "uniform vec4 uPLPos[4];\n" +
            "uniform vec3 uPLCol[4];\n" +
            "void main() {\n" +
            "  vec4 tex = texture2D(uTex, vUv);\n" +
            "  vec3 N = vNorm / max(length(vNorm), 0.001);\n" +
            "  vec3 vd = uCamPos - vWorld;\n" +
            "  float camD = length(vd);\n" +
            "  vec3 V = vd / max(camD, 0.001);\n" +
            "  vec3 L = normalize(uSunDir);\n" +
            "  vec3 amb = mix(uSkyHor * 0.55 + vec3(0.08), uSkyTop * 0.95 + vec3(0.22), N.y * 0.5 + 0.5) * vAo;\n" +
            "  float diff = max(dot(N, L), 0.0);\n" +
            "  vec3 hv = L + V;\n" +
            "  vec3 H = hv / max(length(hv), 0.001);\n" +
            "  float spec = pow(max(dot(N, H), 0.0001), 22.0) * tex.a * 0.45;\n" +
            "  vec3 light = amb + uSunCol * (diff * 0.58 * vAo);\n" +
            "  vec3 specSum = uSunCol * spec;\n" +
            "  for (int i = 0; i < 4; i++) {\n" +
            "    vec3 d = uPLPos[i].xyz - vWorld;\n" +
            "    float dist = length(d);\n" +
            "    float att = clamp(1.0 - dist * uPLPos[i].w, 0.0, 1.0);\n" +
            "    att *= att;\n" +
            "    vec3 plDir = d / max(dist, 0.001);\n" +
            "    float pd = max(dot(N, plDir), 0.0) * 0.85 + 0.15;\n" +
            "    light += uPLCol[i] * (pd * att * 0.95);\n" +
            "    vec3 phv = plDir + V;\n" +
            "    vec3 pH = phv / max(length(phv), 0.001);\n" +
            "    specSum += uPLCol[i] * (pow(max(dot(N, pH), 0.0001), 20.0) * tex.a * att * 0.65);\n" +
            "  }\n" +
            "  vec3 col = tex.rgb * light + specSum;\n" +
            "  float fog = clamp((camD - 9.0) / 23.0, 0.0, 0.88);\n" +
            "  col = mix(col, uSkyHor, fog);\n" +
            "  gl_FragColor = vec4(col, 1.0);\n" +
            "}\n";

    private static final String MESH_VS =
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNorm;\n" +
            "attribute vec4 aCol;\n" +
            "uniform mat4 uMVP;\n" +
            "uniform mat4 uModel;\n" +
            "varying vec3 vNorm;\n" +
            "varying vec3 vWorld;\n" +
            "varying vec4 vCol;\n" +
            "void main() {\n" +
            "  vWorld = (uModel * vec4(aPos, 1.0)).xyz;\n" +
            "  vNorm = (uModel * vec4(aNorm, 0.0)).xyz;\n" +
            "  vCol = aCol;\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String MESH_FS =
            "precision mediump float;\n" +
            "varying vec3 vNorm;\n" +
            "varying vec3 vWorld;\n" +
            "varying vec4 vCol;\n" +
            "uniform vec4 uTint;\n" +
            "uniform vec3 uCamPos;\n" +
            "uniform vec3 uSunDir;\n" +
            "uniform vec3 uSunCol;\n" +
            "uniform vec3 uSkyTop;\n" +
            "uniform vec3 uSkyHor;\n" +
            "uniform vec4 uPLPos[4];\n" +
            "uniform vec3 uPLCol[4];\n" +
            "uniform float uFogAmt;\n" +
            "void main() {\n" +
            "  vec3 N = vNorm / max(length(vNorm), 0.001);\n" +
            "  vec3 vd = uCamPos - vWorld;\n" +
            "  float camD = length(vd);\n" +
            "  vec3 V = vd / max(camD, 0.001);\n" +
            "  vec3 L = normalize(uSunDir);\n" +
            "  vec3 base = vCol.rgb * uTint.rgb;\n" +
            "  float shininess = vCol.a;\n" +
            "  vec3 amb = mix(uSkyHor * 0.62 + vec3(0.12), uSkyTop + vec3(0.30), N.y * 0.5 + 0.5);\n" +
            "  float diff = max(dot(N, L), 0.0);\n" +
            "  vec3 hv = L + V;\n" +
            "  vec3 H = hv / max(length(hv), 0.001);\n" +
            "  float spec = pow(max(dot(N, H), 0.0001), 26.0) * shininess * 0.65;\n" +
            "  float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0001), 3.0) * 0.26;\n" +
            "  vec3 light = amb + uSunCol * (diff * 0.72);\n" +
            "  vec3 specSum = uSunCol * spec + (uSkyHor + vec3(0.25)) * rim;\n" +
            "  for (int i = 0; i < 4; i++) {\n" +
            "    vec3 d = uPLPos[i].xyz - vWorld;\n" +
            "    float dist = length(d);\n" +
            "    float att = clamp(1.0 - dist * uPLPos[i].w, 0.0, 1.0);\n" +
            "    att *= att;\n" +
            "    vec3 plDir = d / max(dist, 0.001);\n" +
            "    light += uPLCol[i] * (max(dot(N, plDir), 0.0) * att);\n" +
            "    vec3 phv = plDir + V;\n" +
            "    vec3 pH = phv / max(length(phv), 0.001);\n" +
            "    specSum += uPLCol[i] * (pow(max(dot(N, pH), 0.0001), 22.0) * shininess * att * 0.65);\n" +
            "  }\n" +
            "  vec3 col = base * light + specSum;\n" +
            "  if (shininess > 0.97) col = mix(col, base * 1.25, 0.75);\n" +
            "  if (uFogAmt > 0.01) {\n" +
            "    float fog = clamp((camD - 9.0) / 23.0, 0.0, 0.85) * uFogAmt;\n" +
            "    col = mix(col, uSkyHor, fog);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(col, uTint.a);\n" +
            "}\n";

    private static final String FX_VS =
            "attribute vec3 aPos;\n" +
            "attribute float aAlpha;\n" +
            "uniform mat4 uMVP;\n" +
            "varying float vAlpha;\n" +
            "void main() {\n" +
            "  vAlpha = aAlpha;\n" +
            "  gl_Position = uMVP * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String FX_FS =
            "precision mediump float;\n" +
            "varying float vAlpha;\n" +
            "uniform vec4 uColor;\n" +
            "void main() {\n" +
            "  gl_FragColor = vec4(uColor.rgb, uColor.a * vAlpha);\n" +
            "}\n";

    private static int compile(int type, String src) {
        int id = GLES20.glCreateShader(type);
        GLES20.glShaderSource(id, src);
        GLES20.glCompileShader(id);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            GLES20.glDeleteShader(id);
            return 0;
        }
        return id;
    }

    private static int link(String vs, String fs) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vs);
        int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        return p;
    }

    private static int createVbo(FloatBuffer fb) {
        if (fb == null || fb.capacity() == 0) return 0;
        int[] ids = new int[1];
        GLES20.glGenBuffers(1, ids, 0);
        fb.position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, fb.capacity() * 4, fb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        return ids[0];
    }

    private static void ensureVbo(MeshBuilder.Mesh m) {
        if (m != null && m.count > 0 && m.vbo == 0) {
            m.vbo = createVbo(m.buf);
        }
    }

    // ================================================================ GL INIT
    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0.05f, 0.07f, 0.12f, 1f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);

        skyProg = link(SKY_VS, SKY_FS);
        sPos = GLES20.glGetAttribLocation(skyProg, "aPos");
        sMVP = GLES20.glGetUniformLocation(skyProg, "uMVP");
        sSkyTop = GLES20.glGetUniformLocation(skyProg, "uSkyTop");
        sSkyHor = GLES20.glGetUniformLocation(skyProg, "uSkyHor");
        sSunDir = GLES20.glGetUniformLocation(skyProg, "uSunDir");
        sSunCol = GLES20.glGetUniformLocation(skyProg, "uSunCol");

        worldProg = link(WORLD_VS, WORLD_FS);
        wPos = GLES20.glGetAttribLocation(worldProg, "aPos");
        wUv = GLES20.glGetAttribLocation(worldProg, "aUv");
        wNorm = GLES20.glGetAttribLocation(worldProg, "aNorm");
        wAo = GLES20.glGetAttribLocation(worldProg, "aAo");
        wMVP = GLES20.glGetUniformLocation(worldProg, "uMVP");
        wTex = GLES20.glGetUniformLocation(worldProg, "uTex");
        wCam = GLES20.glGetUniformLocation(worldProg, "uCamPos");
        wSunDir = GLES20.glGetUniformLocation(worldProg, "uSunDir");
        wSunCol = GLES20.glGetUniformLocation(worldProg, "uSunCol");
        wSkyTop = GLES20.glGetUniformLocation(worldProg, "uSkyTop");
        wSkyHor = GLES20.glGetUniformLocation(worldProg, "uSkyHor");
        wPLPos = GLES20.glGetUniformLocation(worldProg, "uPLPos");
        wPLCol = GLES20.glGetUniformLocation(worldProg, "uPLCol");

        meshProg = link(MESH_VS, MESH_FS);
        mPos = GLES20.glGetAttribLocation(meshProg, "aPos");
        mNorm = GLES20.glGetAttribLocation(meshProg, "aNorm");
        mCol = GLES20.glGetAttribLocation(meshProg, "aCol");
        mMVP = GLES20.glGetUniformLocation(meshProg, "uMVP");
        mModel = GLES20.glGetUniformLocation(meshProg, "uModel");
        mTint = GLES20.glGetUniformLocation(meshProg, "uTint");
        mCam = GLES20.glGetUniformLocation(meshProg, "uCamPos");
        mSunDir = GLES20.glGetUniformLocation(meshProg, "uSunDir");
        mSunCol = GLES20.glGetUniformLocation(meshProg, "uSunCol");
        mSkyTop = GLES20.glGetUniformLocation(meshProg, "uSkyTop");
        mSkyHor = GLES20.glGetUniformLocation(meshProg, "uSkyHor");
        mPLPos = GLES20.glGetUniformLocation(meshProg, "uPLPos");
        mPLCol = GLES20.glGetUniformLocation(meshProg, "uPLCol");
        mFogAmt = GLES20.glGetUniformLocation(meshProg, "uFogAmt");

        fxProg = link(FX_VS, FX_FS);
        fPos = GLES20.glGetAttribLocation(fxProg, "aPos");
        fAlpha = GLES20.glGetAttribLocation(fxProg, "aAlpha");
        fMVP = GLES20.glGetUniformLocation(fxProg, "uMVP");
        fColor = GLES20.glGetUniformLocation(fxProg, "uColor");

        Textures.build();
        GLES20.glGenTextures(texIds.length, texIds, 0);
        for (int i = 1; i <= 8; i++) uploadTexMipmap(texIds[i], Textures.wall[i]);
        uploadTexMipmap(texIds[9], Textures.floors[0]);
        uploadTexMipmap(texIds[10], Textures.floors[1]);
        uploadTexMipmap(texIds[11], Textures.floors[2]);
        uploadTexMipmap(texIds[12], Textures.ceil);
        uploadTexMipmap(texIds[13], Textures.trim);

        // Fresh GL context -> build models & upload GPU VBOs
        models = MeshBuilder.buildAll();
        buildSkyCubeVbo();
        ByteBuffer lb = ByteBuffer.allocateDirect(8 * 4);
        lb.order(ByteOrder.nativeOrder());
        lineBuf = lb.asFloatBuffer();

        for (int i = 0; i < worldVbos.length; i++) worldVbos[i] = 0;
        world = null;
        builtMapIndex = -1;
        glReady = true;
        lastTime = System.nanoTime();
    }

    private void rebuildWorldVbos(int mapIdx) {
        for (int i = 1; i < worldVbos.length; i++) {
            if (worldVbos[i] != 0) {
                int[] del = {worldVbos[i]};
                GLES20.glDeleteBuffers(1, del, 0);
                worldVbos[i] = 0;
            }
        }
        if (world != null && world.lampCores != null && world.lampCores.vbo != 0) {
            int[] del = {world.lampCores.vbo};
            GLES20.glDeleteBuffers(1, del, 0);
        }
        world = WorldBuilder.build(gs.map, mapIdx);
        for (int i = 1; i < 12; i++) {
            worldVbos[i] = createVbo(world.texBufs[i]);
        }
        ensureVbo(world.lampCores);
        builtMapIndex = mapIdx;
    }

    private void uploadTexMipmap(int id, int[] pixels) {
        int T = Textures.T;
        byte[] rgba = new byte[T * T * 4];
        for (int y = 0; y < T; y++) {
            int srcY = T - 1 - y;
            for (int x = 0; x < T; x++) {
                int c = pixels[srcY * T + x];
                int o = (y * T + x) * 4;
                rgba[o] = (byte) ((c >> 16) & 255);
                rgba[o + 1] = (byte) ((c >> 8) & 255);
                rgba[o + 2] = (byte) (c & 255);
                rgba[o + 3] = (byte) ((c >>> 24) & 255);
            }
        }
        ByteBuffer bb = ByteBuffer.allocateDirect(rgba.length);
        bb.order(ByteOrder.nativeOrder());
        bb.put(rgba);
        bb.position(0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, T, T, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bb);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private void buildSkyCubeVbo() {
        float s = 45f;
        float[] v = {
            -s,-s, s,  s,-s, s,  s, s, s, -s,-s, s,  s, s, s, -s, s, s,
             s,-s,-s, -s,-s,-s, -s, s,-s,  s,-s,-s, -s, s,-s,  s, s,-s,
            -s, s, s,  s, s, s,  s, s,-s, -s, s, s,  s, s,-s, -s, s,-s,
            -s,-s,-s,  s,-s,-s,  s,-s, s, -s,-s,-s,  s,-s, s, -s,-s, s,
             s,-s, s,  s,-s,-s,  s, s,-s,  s,-s, s,  s, s,-s,  s, s, s,
            -s,-s,-s, -s,-s, s, -s, s, s, -s,-s,-s, -s, s, s, -s, s,-s
        };
        ByteBuffer bb = ByteBuffer.allocateDirect(v.length * 4);
        bb.order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        fb.put(v);
        fb.position(0);
        skyVbo = createVbo(fb);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        GLES20.glViewport(0, 0, width, height);
        float aspect = (float) width / height;
        Matrix.perspectiveM(proj, 0, 68f, aspect, 0.10f, 85f);
        Matrix.perspectiveM(vmProj, 0, 54f, aspect, 0.04f, 6f);
    }

    // ================================================================ MATRIX STACK
    private void resetStack() {
        sp = 0;
        Matrix.setIdentityM(stack[0], 0);
    }

    private void push() {
        System.arraycopy(stack[sp], 0, stack[sp + 1], 0, 16);
        sp++;
    }

    private void pop() {
        if (sp > 0) sp--;
    }

    private void tr(float x, float y, float z) {
        Matrix.translateM(stack[sp], 0, x, y, z);
    }

    private void rotY(float deg) {
        if (deg != 0f) Matrix.rotateM(stack[sp], 0, deg, 0f, 1f, 0f);
    }

    private void rotX(float deg) {
        if (deg != 0f) Matrix.rotateM(stack[sp], 0, deg, 1f, 0f, 0f);
    }

    private void rotZ(float deg) {
        if (deg != 0f) Matrix.rotateM(stack[sp], 0, deg, 0f, 0f, 1f);
    }

    private void sc(float sx, float sy, float sz) {
        Matrix.scaleM(stack[sp], 0, sx, sy, sz);
    }

    // ================================================================ FRAME RENDER
    @Override
    public void onDrawFrame(GL10 gl) {
        if (!glReady) return;
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - lastTime) / 1_000_000_000f);
        lastTime = now;

        int curState;
        int mapIdx;
        synchronized (gs) {
            gs.update(dt);
            curState = gs.state;
            mapIdx = gs.mapIndex;
            if (gs.mapDirty || world == null || builtMapIndex != mapIdx) {
                rebuildWorldVbos(mapIdx);
                gs.mapDirty = false;
            }
        }

        if (curState == GameState.MENU) {
            renderLobbyScene(mapIdx);
        } else {
            renderGameplayScene(mapIdx);
        }
    }

    private void selectDynamicLights(float refX, float refZ, boolean lobby, float muzX, float muzY, float muzZ, float flash) {
        for (int i = 0; i < 16; i++) plPos[i] = 0f;
        for (int i = 0; i < 12; i++) plCol[i] = 0f;

        if (lobby) {
            plPos[0] = refX + 1.4f; plPos[1] = 2.3f; plPos[2] = refZ + 1.6f; plPos[3] = 1f / 6.5f;
            plCol[0] = 1.0f; plCol[1] = 0.85f; plCol[2] = 0.65f;

            plPos[4] = refX - 1.5f; plPos[5] = 1.9f; plPos[6] = refZ - 1.2f; plPos[7] = 1f / 6.0f;
            plCol[3] = 0.25f; plCol[4] = 0.82f; plCol[5] = 1.0f;

            plPos[8] = refX; plPos[9] = 0.25f; plPos[10] = refZ; plPos[11] = 1f / 2.8f;
            plCol[6] = 0.15f; plCol[7] = 0.65f; plCol[8] = 0.95f;
            return;
        }

        if (flash > 0.01f) {
            plPos[0] = muzX; plPos[1] = muzY; plPos[2] = muzZ; plPos[3] = 1f / 9.5f;
            plCol[0] = 1.35f * flash; plCol[1] = 0.92f * flash; plCol[2] = 0.38f * flash;
        }

        if (world == null) return;
        List<WorldBuilder.SceneLight> lights = world.lights;
        int n = lights.size();
        int b0 = -1, b1 = -1, b2 = -1;
        float d0 = 1e9f, d1 = 1e9f, d2 = 1e9f;
        for (int i = 0; i < n; i++) {
            WorldBuilder.SceneLight l = lights.get(i);
            float dx = l.x - refX, dz = l.z - refZ;
            float d = dx * dx + dz * dz;
            if (d < d0) {
                d2 = d1; b2 = b1; d1 = d0; b1 = b0; d0 = d; b0 = i;
            } else if (d < d1) {
                d2 = d1; b2 = b1; d1 = d; b1 = i;
            } else if (d < d2) {
                d2 = d; b2 = i;
            }
        }
        int[] picks = {b0, b1, b2};
        for (int s = 0; s < 3; s++) {
            if (picks[s] < 0) continue;
            WorldBuilder.SceneLight l = lights.get(picks[s]);
            int po = (s + 1) * 4, co = (s + 1) * 3;
            plPos[po] = l.x; plPos[po + 1] = l.y; plPos[po + 2] = l.z; plPos[po + 3] = 1f / l.radius;
            plCol[co] = l.r; plCol[co + 1] = l.g; plCol[co + 2] = l.b;
        }
    }

    // ---------------------------------------------------------------- LOBBY 3D SHOWCASE
    private void renderLobbyScene(int mapIdx) {
        float[] st = Level.PLAYER_START[mapIdx];
        float opX = st[0] + 0.5f;
        float opZ = st[1] + 0.5f;
        float camOrbit = (float) Math.sin(gs.time * 0.45f) * 0.08f;
        float camDist = 2.55f;
        float camAng = -1.15f + camOrbit;
        float eyeX = opX + (float) Math.cos(camAng) * camDist;
        float eyeY = 1.18f;
        float eyeZ = opZ + (float) Math.sin(camAng) * camDist;

        float lookX = opX + 0.05f;
        float lookY = 1.02f;
        float lookZ = opZ;

        float aspect = (float) width / height;
        Matrix.perspectiveM(proj, 0, 48f, aspect, 0.10f, 85f);
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, lookX, lookY, lookZ, 0f, 1f, 0f);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        selectDynamicLights(opX, opZ, true, 0, 0, 0, 0);

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        drawSkybox(eyeX, eyeY, eyeZ, mapIdx);
        drawWorldGeometry(eyeX, eyeY, eyeZ, mapIdx);

        GLES20.glUseProgram(meshProg);
        uploadMeshSceneUniforms(eyeX, eyeY, eyeZ, mapIdx, 1.0f);

        synchronized (gs) {
            drawPropsAndPickups();

            resetStack();
            tr(opX, 0.01f, opZ);
            rotY(gs.time * 12f);
            drawMesh(models.lobbyPad, vp, 1f, 1f, 1f, 1f);

            resetStack();
            tr(opX - 1.15f, 0f, opZ - 0.95f);
            rotY(28f);
            drawMesh(models.props[0], vp, 1f, 1f, 1f, 1f);

            resetStack();
            tr(opX + 1.10f, 0f, opZ - 1.15f);
            drawMesh(models.props[1], vp, 1f, 1f, 1f, 1f);

            GLES20.glUniform1f(mFogAmt, 0.0f);
            float faceCamDeg = (float) Math.toDegrees(Math.atan2(eyeX - opX, eyeZ - opZ)) + gs.lobbyYaw;
            drawHuman(3, opX, opZ, faceCamDeg, 1.04f, gs.time, 0f, false, false, false, 0f, true, gs.lobbyWeapon);
        }

        Matrix.perspectiveM(proj, 0, 68f, aspect, 0.10f, 85f);
    }

    // ---------------------------------------------------------------- GAMEPLAY 3D SCENE
    private void renderGameplayScene(int mapIdx) {
        float bobY, shakeX = 0f, shakeY = 0f, posX, posY, pitch, dirX, dirY, flash;
        synchronized (gs) {
            bobY = (float) Math.sin(gs.bobT) * 0.045f * gs.moveAmt;
            if (gs.shake > 0f) {
                shakeX = (gs.rnd.nextFloat() - 0.5f) * gs.shake * 0.05f;
                shakeY = (gs.rnd.nextFloat() - 0.5f) * gs.shake * 0.04f;
            }
            posX = gs.posX;
            posY = gs.posY;
            pitch = gs.pitch;
            dirX = gs.dirX;
            dirY = gs.dirY;
            flash = gs.flashT > 0f ? Math.min(1f, gs.flashT / 0.065f) : 0f;
        }

        float eyeX = posX + shakeX;
        float eyeY = GameState.EYE_H + bobY + shakeY;
        float eyeZ = posY;
        float cp = (float) Math.cos(pitch);
        float spPitch = (float) Math.sin(pitch);
        float lookX = eyeX + dirX * cp;
        float lookY = eyeY + spPitch;
        float lookZ = eyeZ + dirY * cp;

        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, lookX, lookY, lookZ, 0f, 1f, 0f);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        float muzX = eyeX + dirX * 0.65f;
        float muzY = eyeY - 0.10f + spPitch * 0.5f;
        float muzZ = eyeZ + dirY * 0.65f;
        selectDynamicLights(eyeX, eyeZ, false, muzX, muzY, muzZ, flash);

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        drawSkybox(eyeX, eyeY, eyeZ, mapIdx);
        drawWorldGeometry(eyeX, eyeY, eyeZ, mapIdx);

        synchronized (gs) {
            drawDropShadows();

            GLES20.glUseProgram(meshProg);
            uploadMeshSceneUniforms(eyeX, eyeY, eyeZ, mapIdx, 1.0f);
            drawPropsAndPickups();

            for (int i = 0; i < gs.shells.size(); i++) {
                GameState.Shell sh = gs.shells.get(i);
                resetStack();
                tr(sh.x, sh.y, sh.z);
                rotY(sh.rot);
                rotX(sh.rot * 0.7f);
                drawMesh(models.shellCasing, vp, 1f, 1f, 1f, 1f);
            }

            for (int i = 0; i < gs.particles.size(); i++) {
                GameState.Particle pt = gs.particles.get(i);
                resetStack();
                tr(pt.x, pt.y, pt.z);
                sc(pt.size, pt.size, pt.size);
                drawMesh(models.unitBox, vp, pt.r, pt.g, pt.b, 1f);
            }

            for (int i = 0; i < gs.enemies.size(); i++) {
                GameState.Enemy e = gs.enemies.get(i);
                float yawDeg = (float) Math.toDegrees(e.yaw);
                drawHuman(e.type, e.x, e.y, yawDeg, e.scale, e.animT, e.moveSpeedCur,
                        e.atkT > 0f, e.hurtT > 0f, e.dead, e.deadT, e.fallBack, 0);
            }

            drawTracers();

            drawViewmodel(mapIdx);
        }
    }

    // ---------------------------------------------------------------- SKY & WORLD PASSES
    private void drawSkybox(float eyeX, float eyeY, float eyeZ, int mapIdx) {
        if (skyVbo == 0) return;
        GLES20.glDepthMask(false);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(skyProg);
        resetStack();
        tr(eyeX, eyeY, eyeZ);
        Matrix.multiplyMM(mvp, 0, vp, 0, stack[0], 0);
        GLES20.glUniformMatrix4fv(sMVP, 1, false, mvp, 0);
        float[] top = Level.SKY_TOP[mapIdx];
        float[] hor = Level.SKY_HORIZON[mapIdx];
        float[] sun = Level.SUN_COLOR[mapIdx];
        GLES20.glUniform3f(sSkyTop, top[0], top[1], top[2]);
        GLES20.glUniform3f(sSkyHor, hor[0], hor[1], hor[2]);
        GLES20.glUniform3f(sSunDir, 0.42f, 0.62f, -0.52f);
        GLES20.glUniform3f(sSunCol, sun[0], sun[1], sun[2]);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyVbo);
        GLES20.glVertexAttribPointer(sPos, 3, GLES20.GL_FLOAT, false, 12, 0);
        GLES20.glEnableVertexAttribArray(sPos);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36);
        GLES20.glDisableVertexAttribArray(sPos);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glDepthMask(true);
    }

    private void drawWorldGeometry(float eyeX, float eyeY, float eyeZ, int mapIdx) {
        if (world == null) return;
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(worldProg);
        GLES20.glUniformMatrix4fv(wMVP, 1, false, vp, 0);
        GLES20.glUniform3f(wCam, eyeX, eyeY, eyeZ);
        float[] top = Level.SKY_TOP[mapIdx];
        float[] hor = Level.SKY_HORIZON[mapIdx];
        float[] sun = Level.SUN_COLOR[mapIdx];
        GLES20.glUniform3f(wSkyTop, top[0], top[1], top[2]);
        GLES20.glUniform3f(wSkyHor, hor[0], hor[1], hor[2]);
        GLES20.glUniform3f(wSunDir, 0.42f, 0.62f, -0.52f);
        GLES20.glUniform3f(wSunCol, sun[0], sun[1], sun[2]);
        GLES20.glUniform4fv(wPLPos, 4, plPos, 0);
        GLES20.glUniform3fv(wPLCol, 4, plCol, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glUniform1i(wTex, 0);

        for (int i = 1; i <= 8; i++) {
            drawWorldVbo(worldVbos[i], world.texCounts[i], texIds[i]);
        }
        drawWorldVbo(worldVbos[9], world.texCounts[9], texIds[9 + mapIdx]);
        drawWorldVbo(worldVbos[10], world.texCounts[10], texIds[12]);
        drawWorldVbo(worldVbos[11], world.texCounts[11], texIds[13]);

        if (world.lampCores != null && world.lampCores.count > 0) {
            GLES20.glUseProgram(meshProg);
            uploadMeshSceneUniforms(eyeX, eyeY, eyeZ, mapIdx, 0.5f);
            resetStack();
            drawMesh(world.lampCores, vp, 1.35f, 1.35f, 1.35f, 1f);
        }
    }

    private void drawWorldVbo(int vbo, int count, int texId) {
        if (vbo == 0 || count <= 0) return;
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        int stride = WorldBuilder.STRIDE_BYTES;
        GLES20.glVertexAttribPointer(wPos, 3, GLES20.GL_FLOAT, false, stride, 0);
        GLES20.glEnableVertexAttribArray(wPos);
        GLES20.glVertexAttribPointer(wUv, 2, GLES20.GL_FLOAT, false, stride, 12);
        GLES20.glEnableVertexAttribArray(wUv);
        GLES20.glVertexAttribPointer(wNorm, 3, GLES20.GL_FLOAT, false, stride, 20);
        GLES20.glEnableVertexAttribArray(wNorm);
        GLES20.glVertexAttribPointer(wAo, 1, GLES20.GL_FLOAT, false, stride, 32);
        GLES20.glEnableVertexAttribArray(wAo);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count);

        GLES20.glDisableVertexAttribArray(wPos);
        GLES20.glDisableVertexAttribArray(wUv);
        GLES20.glDisableVertexAttribArray(wNorm);
        GLES20.glDisableVertexAttribArray(wAo);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    // ---------------------------------------------------------------- MESH & VFX HELPERS
    private void uploadMeshSceneUniforms(float eyeX, float eyeY, float eyeZ, int mapIdx, float fogAmt) {
        GLES20.glUniform3f(mCam, eyeX, eyeY, eyeZ);
        float[] top = Level.SKY_TOP[mapIdx];
        float[] hor = Level.SKY_HORIZON[mapIdx];
        float[] sun = Level.SUN_COLOR[mapIdx];
        GLES20.glUniform3f(mSkyTop, top[0], top[1], top[2]);
        GLES20.glUniform3f(mSkyHor, hor[0], hor[1], hor[2]);
        GLES20.glUniform3f(mSunDir, 0.42f, 0.62f, -0.52f);
        GLES20.glUniform3f(mSunCol, sun[0], sun[1], sun[2]);
        GLES20.glUniform4fv(mPLPos, 4, plPos, 0);
        GLES20.glUniform3fv(mPLCol, 4, plCol, 0);
        GLES20.glUniform1f(mFogAmt, fogAmt);
    }

    private void drawMesh(MeshBuilder.Mesh m, float[] viewProj, float trR, float trG, float trB, float alpha) {
        if (m == null || m.count <= 0) return;
        ensureVbo(m);
        if (m.vbo == 0) return;

        Matrix.multiplyMM(mvp, 0, viewProj, 0, stack[sp], 0);
        GLES20.glUniformMatrix4fv(mMVP, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(mModel, 1, false, stack[sp], 0);
        GLES20.glUniform4f(mTint, trR, trG, trB, alpha);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, m.vbo);
        int stride = MeshBuilder.STRIDE_BYTES;
        GLES20.glVertexAttribPointer(mPos, 3, GLES20.GL_FLOAT, false, stride, 0);
        GLES20.glEnableVertexAttribArray(mPos);
        GLES20.glVertexAttribPointer(mNorm, 3, GLES20.GL_FLOAT, false, stride, 12);
        GLES20.glEnableVertexAttribArray(mNorm);
        GLES20.glVertexAttribPointer(mCol, 4, GLES20.GL_FLOAT, false, stride, 24);
        GLES20.glEnableVertexAttribArray(mCol);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, m.count);

        GLES20.glDisableVertexAttribArray(mPos);
        GLES20.glDisableVertexAttribArray(mNorm);
        GLES20.glDisableVertexAttribArray(mCol);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    private void drawPropsAndPickups() {
        for (int i = 0; i < gs.props.size(); i++) {
            GameState.Prop pr = gs.props.get(i);
            resetStack();
            tr(pr.x, 0f, pr.y);
            rotY((pr.x * 37f + pr.y * 53f) % 360f);
            drawMesh(models.props[pr.type], vp, 1f, 1f, 1f, 1f);
        }
        for (int i = 0; i < gs.picks.size(); i++) {
            GameState.Pick pk = gs.picks.get(i);
            if (!pk.active) continue;
            float bob = 0.34f + 0.07f * (float) Math.sin(gs.time * 3.2f + pk.x * 2f);
            float spin = gs.time * 78f + pk.x * 45f;
            resetStack();
            tr(pk.x, bob, pk.y);
            rotY(spin);
            if (pk.type >= 2) rotX(-12f);
            drawMesh(models.picks[pk.type], vp, 1.1f, 1.1f, 1.1f, 1f);
        }
    }

    private void drawDropShadows() {
        MeshBuilder.Mesh sh = models.dropShadow;
        ensureVbo(sh);
        if (sh.vbo == 0) return;

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        GLES20.glUseProgram(fxProg);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, sh.vbo);
        int stride = MeshBuilder.STRIDE_BYTES;
        GLES20.glVertexAttribPointer(fPos, 3, GLES20.GL_FLOAT, false, stride, 0);
        GLES20.glEnableVertexAttribArray(fPos);
        GLES20.glVertexAttribPointer(fAlpha, 1, GLES20.GL_FLOAT, false, stride, 36);
        GLES20.glEnableVertexAttribArray(fAlpha);

        GLES20.glUniform4f(fColor, 0f, 0f, 0f, 0.85f);
        for (int i = 0; i < gs.enemies.size(); i++) {
            GameState.Enemy e = gs.enemies.get(i);
            resetStack();
            tr(e.x, 0f, e.y);
            float rad = e.dead ? 1.25f : (0.85f * e.scale);
            sc(rad, 1f, rad);
            Matrix.multiplyMM(mvp, 0, vp, 0, stack[0], 0);
            GLES20.glUniformMatrix4fv(fMVP, 1, false, mvp, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sh.count);
        }
        for (int i = 0; i < gs.props.size(); i++) {
            GameState.Prop pr = gs.props.get(i);
            resetStack();
            tr(pr.x, 0f, pr.y);
            sc(1.05f, 1f, 1.05f);
            Matrix.multiplyMM(mvp, 0, vp, 0, stack[0], 0);
            GLES20.glUniformMatrix4fv(fMVP, 1, false, mvp, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sh.count);
        }
        for (int i = 0; i < gs.picks.size(); i++) {
            GameState.Pick pk = gs.picks.get(i);
            if (!pk.active) continue;
            if (pk.type == 0) GLES20.glUniform4f(fColor, 0.2f, 1.0f, 0.55f, 0.65f);
            else if (pk.type == 1) GLES20.glUniform4f(fColor, 1.0f, 0.82f, 0.25f, 0.65f);
            else GLES20.glUniform4f(fColor, 0.25f, 0.78f, 1.0f, 0.75f);
            resetStack();
            tr(pk.x, 0.004f, pk.y);
            sc(0.88f, 1f, 0.88f);
            Matrix.multiplyMM(mvp, 0, vp, 0, stack[0], 0);
            GLES20.glUniformMatrix4fv(fMVP, 1, false, mvp, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sh.count);
        }

        GLES20.glDisableVertexAttribArray(fPos);
        GLES20.glDisableVertexAttribArray(fAlpha);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void drawTracers() {
        if (gs.tracers.isEmpty()) return;
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);
        GLES20.glUseProgram(fxProg);
        GLES20.glUniformMatrix4fv(fMVP, 1, false, vp, 0);
        GLES20.glLineWidth(3.5f);

        FloatBuffer alphaSlice = lineBuf.duplicate();
        for (int i = 0; i < gs.tracers.size(); i++) {
            GameState.Tracer t = gs.tracers.get(i);
            float a = Math.max(0f, t.life / t.maxLife);
            lineBuf.position(0);
            lineBuf.put(t.x0); lineBuf.put(t.y0); lineBuf.put(t.z0); lineBuf.put(0.2f * a);
            lineBuf.put(t.x1); lineBuf.put(t.y1); lineBuf.put(t.z1); lineBuf.put(1.0f * a);

            lineBuf.position(0);
            GLES20.glVertexAttribPointer(fPos, 3, GLES20.GL_FLOAT, false, 16, lineBuf);
            GLES20.glEnableVertexAttribArray(fPos);
            alphaSlice.position(3);
            GLES20.glVertexAttribPointer(fAlpha, 1, GLES20.GL_FLOAT, false, 16, alphaSlice);
            GLES20.glEnableVertexAttribArray(fAlpha);
            GLES20.glUniform4f(fColor, t.r, t.g, t.b, 0.95f);
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2);
        }
        GLES20.glDisableVertexAttribArray(fPos);
        GLES20.glDisableVertexAttribArray(fAlpha);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ================================================================ 12-JOINT 3D HUMAN
    private void drawHuman(int t, float wx, float wz, float yawDeg, float scale,
                           float animT, float moveAmp, boolean atk, boolean hurt,
                           boolean dead, float deadT, boolean fallBack, int lobbyWep) {
        float ph = animT * 6.8f;
        float sinP = (float) Math.sin(ph);
        float cosP = (float) Math.cos(ph);
        float wMul = (t == 2) ? 1.24f : 1.0f;

        float trR = hurt ? 1.55f : 1f;
        float trG = hurt ? 0.72f : 1f;
        float trB = hurt ? 0.72f : 1f;

        float hipY = 0.82f * scale;
        float collapse = 0f;
        if (dead) {
            collapse = Math.min(1f, deadT / 0.42f);
            collapse = collapse * collapse * (3f - 2f * collapse);
            hipY = (0.82f * (1f - collapse) + 0.14f * collapse) * scale;
        } else {
            hipY += Math.abs(sinP) * 0.042f * moveAmp * scale;
        }

        resetStack();
        tr(wx, hipY, wz);
        rotY(yawDeg);
        sc(scale, scale, scale);

        if (dead) {
            rotX(fallBack ? -86f * collapse : 86f * collapse);
        }

        float strideL = dead ? -15f * collapse : (-sinP * 38f * moveAmp);
        float strideR = dead ? 10f * collapse : (sinP * 38f * moveAmp);
        float kneeL = dead ? 35f * collapse : (Math.max(0f, -cosP * 0.75f + 0.35f) * 54f * moveAmp);
        float kneeR = dead ? 22f * collapse : (Math.max(0f, cosP * 0.75f + 0.35f) * 54f * moveAmp);

        if (t == 3) {
            push();
            tr(-0.115f, 0f, 0.02f);
            rotZ(-5f); rotX(-6f);
            drawMesh(models.thigh[t], vp, 1f, 1f, 1f, 1f);
            tr(0f, -0.39f, 0f);
            rotX(8f);
            drawMesh(models.shin[t], vp, 1f, 1f, 1f, 1f);
            pop();

            push();
            tr(0.115f, 0f, -0.03f);
            rotZ(5f); rotX(7f);
            drawMesh(models.thigh[t], vp, 1f, 1f, 1f, 1f);
            tr(0f, -0.39f, 0f);
            rotX(6f);
            drawMesh(models.shin[t], vp, 1f, 1f, 1f, 1f);
            pop();
        } else {
            push();
            tr(-0.105f * wMul, 0f, 0f);
            rotX(strideL);
            drawMesh(models.thigh[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.39f, 0f);
            rotX(kneeL);
            drawMesh(models.shin[t], vp, trR, trG, trB, 1f);
            pop();

            push();
            tr(0.105f * wMul, 0f, 0f);
            rotX(strideR);
            drawMesh(models.thigh[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.39f, 0f);
            rotX(kneeR);
            drawMesh(models.shin[t], vp, trR, trG, trB, 1f);
            pop();
        }

        push();
        float breath = (float) Math.sin(animT * 2.3f) * 1.6f;
        if (!dead) {
            rotX(moveAmp * 9f + breath + (hurt ? -14f : 0f));
            rotY(sinP * 7f * moveAmp + (hurt ? 12f : 0f));
        }
        drawMesh(models.torso[t], vp, trR, trG, trB, 1f);

        push();
        tr(0f, 0.57f, 0f);
        if (!dead) {
            rotY(-sinP * 5f * moveAmp + (t == 3 ? (float) Math.sin(animT * 1.1f) * 8f : 0f));
            rotX(-moveAmp * 6f + (hurt ? -12f : 0f));
        }
        drawMesh(models.head[t], vp, trR, trG, trB, 1f);
        pop();

        if (t == 0) {
            float slashR = atk ? -105f : (sinP * 36f * moveAmp - 18f);
            float elbowR = atk ? -28f : -38f;
            push();
            tr(-0.225f, 0.48f, 0f);
            rotZ(-8f);
            rotX(dead ? -25f : (-sinP * 34f * moveAmp - 12f));
            drawMesh(models.upperArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.27f, 0f);
            rotX(-35f);
            drawMesh(models.foreArm[t], vp, trR, trG, trB, 1f);
            pop();

            push();
            tr(0.225f, 0.48f, 0f);
            rotZ(atk ? -15f : 8f);
            rotX(dead ? -35f : slashR);
            drawMesh(models.upperArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.27f, 0f);
            rotX(elbowR);
            drawMesh(models.foreArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.24f, 0.02f);
            rotX(78f);
            drawMesh(models.enemyMachete, vp, 1f, 1f, 1f, 1f);
            pop();
        } else if (t == 1 || t == 3) {
            float aimKick = atk ? 10f : 0f;
            boolean lowReady = (t == 3);
            push();
            tr(0.225f, 0.48f, 0f);
            rotZ(8f);
            rotX(dead ? -30f : (lowReady ? -36f : -58f + aimKick));
            rotY(lowReady ? -12f : -10f);
            drawMesh(models.upperArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.27f, 0f);
            rotX(lowReady ? -52f : -46f);
            drawMesh(models.foreArm[t], vp, trR, trG, trB, 1f);
            pop();

            push();
            tr(-0.225f, 0.48f, 0f);
            rotY(lowReady ? 28f : 32f);
            rotX(dead ? -25f : (lowReady ? -48f : -66f + aimKick));
            drawMesh(models.upperArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.27f, 0f);
            rotX(lowReady ? -42f : -34f);
            drawMesh(models.foreArm[t], vp, trR, trG, trB, 1f);
            pop();

            if (!dead) {
                push();
                if (lowReady) {
                    tr(0.06f, 0.25f, 0.26f);
                    rotY(-18f);
                    rotX(18f);
                    drawMesh(models.tpWeapon[lobbyWep], vp, 1f, 1f, 1f, 1f);
                } else {
                    tr(0.08f, 0.36f, 0.28f - (atk ? 0.04f : 0f));
                    drawMesh(models.enemyCarbine, vp, 1f, 1f, 1f, 1f);
                    if (atk) {
                        tr(0f, 0.02f, 0.64f);
                        rotZ(animT * 400f);
                        drawMesh(models.muzzleFlash, vp, 1.4f, 1.2f, 0.8f, 1f);
                    }
                }
                pop();
            }
        } else {
            push();
            tr(0.28f, 0.47f, 0f);
            rotX(dead ? -25f : -38f);
            drawMesh(models.upperArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.27f, 0f);
            rotX(-54f);
            drawMesh(models.foreArm[t], vp, trR, trG, trB, 1f);
            pop();

            push();
            tr(-0.28f, 0.47f, 0f);
            rotY(24f);
            rotX(dead ? -25f : -46f);
            drawMesh(models.upperArm[t], vp, trR, trG, trB, 1f);
            tr(0f, -0.27f, 0f);
            rotX(-44f);
            drawMesh(models.foreArm[t], vp, trR, trG, trB, 1f);
            pop();

            if (!dead) {
                push();
                tr(0.04f, 0.22f, 0.30f - (atk ? 0.03f : 0f));
                drawMesh(models.enemyMinigun, vp, 1f, 1f, 1f, 1f);
                if (atk) {
                    tr(0f, 0f, 0.72f);
                    rotZ(animT * 720f);
                    sc(1.3f, 1.3f, 1.3f);
                    drawMesh(models.muzzleFlash, vp, 1.4f, 1.2f, 0.8f, 1f);
                }
                pop();
            }
        }

        pop();
    }

    // ================================================================ 3D VIEWMODEL GUN + HANDS
    private void drawViewmodel(int mapIdx) {
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glUseProgram(meshProg);

        GLES20.glUniform3f(mCam, 0f, 0f, 0f);
        float[] top = Level.SKY_TOP[mapIdx];
        float[] hor = Level.SKY_HORIZON[mapIdx];
        float[] sun = Level.SUN_COLOR[mapIdx];
        GLES20.glUniform3f(mSkyTop, top[0], top[1], top[2]);
        GLES20.glUniform3f(mSkyHor, hor[0], hor[1], hor[2]);
        GLES20.glUniform3f(mSunDir, 0.35f, 0.80f, 0.45f);
        GLES20.glUniform3f(mSunCol, sun[0], sun[1], sun[2]);
        GLES20.glUniform1f(mFogAmt, 0.0f);

        float flash = gs.flashT > 0f ? Math.min(1f, gs.flashT / 0.065f) : 0f;
        float[] vmPLPos = new float[16];
        float[] vmPLCol = new float[12];
        if (flash > 0.01f) {
            vmPLPos[0] = 0.16f; vmPLPos[1] = -0.10f; vmPLPos[2] = -0.75f; vmPLPos[3] = 1f / 2.5f;
            vmPLCol[0] = 1.6f * flash; vmPLCol[1] = 1.1f * flash; vmPLCol[2] = 0.45f * flash;
        }
        GLES20.glUniform4fv(mPLPos, 4, vmPLPos, 0);
        GLES20.glUniform3fv(mPLCol, 4, vmPLCol, 0);

        float bobX = (float) Math.sin(gs.bobT) * 0.014f * gs.moveAmt;
        float bobY = -Math.abs((float) Math.cos(gs.bobT)) * 0.014f * gs.moveAmt;
        float swX = gs.swayX * 0.014f;
        float swY = gs.swayY * 0.012f;
        float rec = gs.recoil;

        resetStack();
        if (gs.weapon == 0) {
            tr(0.18f + bobX + swX, -0.19f + bobY + swY + rec * 0.018f, -0.44f + rec * 0.048f);
            rotY(-3.5f + gs.swayX * 2.5f);
            rotX(rec * 11.5f + gs.swayY * 2.0f);
            rotZ(-rec * 2.5f);

            drawMesh(models.vmPistolFrame, vmProj, 1f, 1f, 1f, 1f);

            push();
            tr(0f, 0f, rec * 0.058f);
            drawMesh(models.vmPistolSlide, vmProj, 1f, 1f, 1f, 1f);
            pop();

            push();
            tr(0.015f, -0.115f, 0.06f);
            rotX(-18f); rotY(-12f);
            drawMesh(models.vmForearm, vmProj, 1f, 1f, 1f, 1f);
            pop();

            push();
            tr(-0.032f, -0.118f, 0.05f);
            rotX(-16f); rotY(22f);
            drawMesh(models.vmForearm, vmProj, 1f, 1f, 1f, 1f);
            pop();

            if (flash > 0.05f) {
                push();
                tr(0f, 0.024f, -0.24f);
                rotZ(gs.time * 900f);
                sc(0.75f, 0.75f, 0.75f);
                drawMesh(models.muzzleFlash, vmProj, 1.4f, 1.2f, 0.9f, 1f);
                pop();
            }
        } else if (gs.weapon == 1) {
            float pumpBack = (float) Math.sin(Math.min(1f, gs.pumpAnim) * Math.PI) * 0.11f;
            tr(0.20f + bobX + swX, -0.21f + bobY + swY + rec * 0.025f, -0.40f + rec * 0.075f);
            rotY(-4.0f + gs.swayX * 2.2f);
            rotX(rec * 13.5f + gs.swayY * 2.0f);

            drawMesh(models.vmShotgunBody, vmProj, 1f, 1f, 1f, 1f);

            push();
            tr(0f, 0f, pumpBack);
            drawMesh(models.vmShotgunPump, vmProj, 1f, 1f, 1f, 1f);
            tr(-0.02f, -0.042f, -0.34f);
            rotY(28f); rotX(-8f);
            drawMesh(models.vmForearm, vmProj, 1f, 1f, 1f, 1f);
            pop();

            push();
            tr(0.02f, -0.105f, 0.08f);
            rotX(-14f); rotY(-10f);
            drawMesh(models.vmForearm, vmProj, 1f, 1f, 1f, 1f);
            pop();

            if (flash > 0.05f) {
                push();
                tr(0f, 0.036f, -0.72f);
                rotZ(gs.time * 900f);
                sc(1.35f, 1.35f, 1.35f);
                drawMesh(models.muzzleFlash, vmProj, 1.4f, 1.2f, 0.9f, 1f);
                pop();
            }
        } else {
            tr(0.195f + bobX + swX, -0.205f + bobY + swY + rec * 0.012f, -0.38f + rec * 0.042f);
            rotY(-3.2f + gs.swayX * 2.2f);
            rotX(rec * 6.5f + gs.swayY * 2.0f);

            drawMesh(models.vmRifleBody, vmProj, 1f, 1f, 1f, 1f);

            push();
            tr(0f, 0f, rec * 0.055f);
            drawMesh(models.vmRifleBolt, vmProj, 1f, 1f, 1f, 1f);
            pop();

            push();
            tr(-0.022f, -0.055f, -0.29f);
            rotY(28f); rotX(-10f);
            drawMesh(models.vmForearm, vmProj, 1f, 1f, 1f, 1f);
            pop();

            push();
            tr(0.02f, -0.115f, 0.05f);
            rotX(-16f); rotY(-10f);
            drawMesh(models.vmForearm, vmProj, 1f, 1f, 1f, 1f);
            pop();

            if (flash > 0.05f) {
                push();
                tr(0f, 0.020f, -0.75f);
                rotZ(gs.time * 1100f);
                sc(1.05f, 1.05f, 1.05f);
                drawMesh(models.muzzleFlash, vmProj, 1.4f, 1.2f, 0.9f, 1f);
                pop();
            }
        }
    }
}
