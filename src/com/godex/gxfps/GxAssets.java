package com.godex.gxfps;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLUtils;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * GX DeadZone v5.0 binary asset loader.
 *  - .gxm static meshes  (magic "STXM": pos3 nrm3 col3 uv2 = 11 floats, non-indexed triangles)
 *  - .gxm skinned mesh   (magic "GSXM": pos3 nrm3 uv2 joints4 weights4 = 16 floats + uint16 indices)
 *  - .gxa animation set  (clips x frames x 22 bones x 3x4 skin matrices + 4x4 weapon socket per frame)
 *  - JPG/PNG textures uploaded with trilinear mipmaps + anisotropic filtering where available.
 */
public final class GxAssets {

    private GxAssets() {}

    public static final int MAGIC_STATIC = 0x4D585453;
    public static final int MAGIC_SKINNED = 0x4D585347;
    public static final int MAGIC_ANIM = 0x41585347;

    /** GPU-resident static mesh (VBO). */
    public static class GpuMesh {
        public int vbo;
        public int vertexCount;
        public float minY, maxY, maxZ;
    }

    /** GPU-resident skinned mesh (VBO + IBO). */
    public static class SkinnedMesh {
        public int vbo, ibo;
        public int vertexCount, indexCount;
    }

    /** CPU animation set: bones[clip][frame][bone*12], gun[clip][frame][16]. */
    public static class AnimSet {
        public int clips, frames, bones;
        public float[][][] bones12;
        public float[][][] gun16;
    }

    public static byte[] readAll(AssetManager am, String path) {
        InputStream in = null;
        try {
            in = am.open(path, AssetManager.ACCESS_STREAMING);
            ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 16);
            byte[] buf = new byte[1 << 15];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static GpuMesh loadStatic(AssetManager am, String path) {
        byte[] raw = readAll(am, path);
        if (raw == null || raw.length < 8) return null;
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int magic = bb.getInt();
        int nv = bb.getInt();
        if (magic != MAGIC_STATIC || nv <= 0) return null;
        FloatBuffer src = bb.slice().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        float[] data = new float[nv * 11];
        src.get(data);
        GpuMesh m = uploadStatic(data, nv);
        float minY = 1e9f, maxY = -1e9f, maxZ = -1e9f;
        for (int i = 0; i < nv; i++) {
            float y = data[i * 11 + 1], z = data[i * 11 + 2];
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (z > maxZ) maxZ = z;
        }
        m.minY = minY; m.maxY = maxY; m.maxZ = maxZ;
        return m;
    }

    public static GpuMesh uploadStatic(float[] data, int nv) {
        FloatBuffer fb = ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(data, 0, nv * 11);
        fb.position(0);
        return uploadStatic(fb, nv);
    }

    public static GpuMesh uploadStatic(FloatBuffer fb, int nv) {
        int[] ids = new int[1];
        GLES20.glGenBuffers(1, ids, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0]);
        fb.position(0);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, nv * 11 * 4, fb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GpuMesh m = new GpuMesh();
        m.vbo = ids[0];
        m.vertexCount = nv;
        return m;
    }

    public static GpuMesh fromMeshBuilder(MeshBuilder.Mesh mesh) {
        if (mesh == null || mesh.vertexCount <= 0) return null;
        return uploadStatic(mesh.buffer, mesh.vertexCount);
    }

    public static SkinnedMesh loadSkinned(AssetManager am, String path) {
        byte[] raw = readAll(am, path);
        if (raw == null || raw.length < 12) return null;
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int magic = bb.getInt();
        int nv = bb.getInt();
        int ni = bb.getInt();
        if (magic != MAGIC_SKINNED) return null;

        ByteBuffer vb = ByteBuffer.allocateDirect(nv * 64).order(ByteOrder.nativeOrder());
        FloatBuffer vfb = vb.asFloatBuffer();
        for (int i = 0; i < nv * 16; i++) vfb.put(bb.getFloat());
        vfb.position(0);

        ByteBuffer ib = ByteBuffer.allocateDirect(ni * 2).order(ByteOrder.nativeOrder());
        ShortBuffer isb = ib.asShortBuffer();
        for (int i = 0; i < ni; i++) isb.put(bb.getShort());
        isb.position(0);

        int[] ids = new int[2];
        GLES20.glGenBuffers(2, ids, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, nv * 64, vfb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1]);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, ni * 2, isb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);

        SkinnedMesh m = new SkinnedMesh();
        m.vbo = ids[0];
        m.ibo = ids[1];
        m.vertexCount = nv;
        m.indexCount = ni;
        return m;
    }

    public static AnimSet loadAnims(AssetManager am, String path) {
        byte[] raw = readAll(am, path);
        if (raw == null || raw.length < 16) return null;
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int magic = bb.getInt();
        if (magic != MAGIC_ANIM) return null;
        AnimSet a = new AnimSet();
        a.clips = bb.getInt();
        a.frames = bb.getInt();
        a.bones = bb.getInt();
        a.bones12 = new float[a.clips][a.frames][a.bones * 12];
        a.gun16 = new float[a.clips][a.frames][16];
        for (int c = 0; c < a.clips; c++)
            for (int f = 0; f < a.frames; f++)
                for (int k = 0; k < a.bones * 12; k++)
                    a.bones12[c][f][k] = bb.getFloat();
        for (int c = 0; c < a.clips; c++)
            for (int f = 0; f < a.frames; f++)
                for (int k = 0; k < 16; k++)
                    a.gun16[c][f][k] = bb.getFloat();
        return a;
    }

    public static Bitmap loadBitmap(AssetManager am, String path) {
        InputStream in = null;
        try {
            in = am.open(path);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inScaled = false;
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Uploads a texture with full mip chain, REPEAT wrap and anisotropic filtering (if supported). */
    /** ULTRA graphics: prefer the 2K set in assets/textures_hd/ when a file exists there. */
    public static boolean hd = false;

    public static int loadTexture(Context ctx, String path, int fallbackTex) {
        Bitmap bmp = null;
        if (hd && path.startsWith("textures/")) bmp = loadBitmap(ctx.getAssets(), "textures_hd/" + path.substring(9));
        if (bmp == null) bmp = loadBitmap(ctx.getAssets(), path);
        if (bmp == null) return fallbackTex;
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        if (ANISO_MAX > 1f) {
            GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, 0x84FE /* GL_TEXTURE_MAX_ANISOTROPY_EXT */, Math.min(8f, ANISO_MAX));
        }
        bmp.recycle();
        return ids[0];
    }

    /** v9: RGBA texture with straight (non-premultiplied) alpha for alpha-tested foliage atlases. */
    public static int loadTextureAlpha(Context ctx, String path, int fallbackTex) {
        InputStream in = null;
        Bitmap bmp = null;
        try {
            in = ctx.getAssets().open(path);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inScaled = false;
            o.inPremultiplied = false;
            bmp = BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable t) {
            bmp = null;
        } finally {
            if (in != null) { try { in.close(); } catch (Throwable ignored) {} }
        }
        if (bmp == null) return fallbackTex;
        int w = bmp.getWidth(), h = bmp.getHeight();
        java.nio.ByteBuffer px = java.nio.ByteBuffer.allocateDirect(w * h * 4).order(java.nio.ByteOrder.nativeOrder());
        bmp.copyPixelsToBuffer(px);          // ARGB_8888 memory layout is R,G,B,A bytes
        px.position(0);
        bmp.recycle();
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        return ids[0];
    }

    /** Large map textures: optional power-of-two downsample, RGB_565 to halve GPU memory, CLAMP wrap. */
    public static int loadTextureScaled(Context ctx, String path, int sample, int fallbackTex) {
        InputStream in = null;
        Bitmap bmp = null;
        try {
            in = ctx.getAssets().open(path);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            o.inScaled = false;
            o.inSampleSize = Math.max(1, sample);
            bmp = BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable t) {
            bmp = null;
        } finally {
            if (in != null) { try { in.close(); } catch (Throwable ignored) {} }
        }
        if (bmp == null) return fallbackTex;
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        if (ANISO_MAX > 1f) GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, 0x84FE, Math.min(8f, ANISO_MAX));
        bmp.recycle();
        return ids[0];
    }

    public static float ANISO_MAX = 1f;

    public static void detectCaps() {
        try {
            String ext = GLES20.glGetString(GLES20.GL_EXTENSIONS);
            if (ext != null && ext.contains("GL_EXT_texture_filter_anisotropic")) {
                float[] v = new float[1];
                GLES20.glGetFloatv(0x84FF /* GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT */, v, 0);
                ANISO_MAX = v[0];
            }
        } catch (Throwable ignored) {
            ANISO_MAX = 1f;
        }
    }

    /** Creates a depth texture + FBO for shadow mapping. Returns {fbo, depthTex}. */
    public static int[] createShadowFbo(int size) {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
        GLES30.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, size, size, 0,
                GLES20.GL_DEPTH_COMPONENT, GLES20.GL_UNSIGNED_INT, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_COMPARE_REF_TO_TEXTURE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_FUNC, GLES20.GL_LEQUAL);

        int[] fbo = new int[1];
        GLES20.glGenFramebuffers(1, fbo, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_TEXTURE_2D, tex[0], 0);
        GLES30.glDrawBuffers(1, new int[]{GLES20.GL_NONE}, 0);
        GLES30.glReadBuffer(GLES20.GL_NONE);
        int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            return new int[]{0, 0};
        }
        return new int[]{fbo[0], tex[0]};
    }
}
