package com.godex.gxfps;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;

/**
 * Procedural 256x256 Mipmapped Texture Generator for GX Dead Zone v4.0 (Free Fire Bermuda Palette).
 * Generates vibrant outdoor grass, paved roads, multi-story stucco/brick houses, hardwood 2nd floors,
 * industrial steel/containers, concrete stairs, terracotta roofs, and glowing hexagonal Gloo Walls.
 */
public final class Textures {

    private Textures() {}

    public static final int S = 256;

    private static int hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >> 13)) * 1274126177;
        return (h ^ (h >> 16)) & 0xFF;
    }

    private static int smoothNoise(int x, int y, int scale, int seed) {
        int gx = x / scale, gy = y / scale;
        float fx = (x % scale) / (float) scale;
        float fy = (y % scale) / (float) scale;
        fx = fx * fx * (3f - 2f * fx);
        fy = fy * fy * (3f - 2f * fy);
        int wrap = Math.max(1, S / scale);
        int gx1 = (gx + 1) % wrap, gy1 = (gy + 1) % wrap;
        int n00 = hash(gx, gy, seed), n10 = hash(gx1, gy, seed);
        int n01 = hash(gx, gy1, seed), n11 = hash(gx1, gy1, seed);
        float nx0 = n00 + (n10 - n00) * fx;
        float nx1 = n01 + (n11 - n01) * fx;
        return (int) (nx0 + (nx1 - nx0) * fy);
    }

    private static int rgb(int r, int g, int b) {
        if (r < 0) r = 0; else if (r > 255) r = 255;
        if (g < 0) g = 0; else if (g > 255) g = 255;
        if (b < 0) b = 0; else if (b > 255) b = 255;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static int uploadTexture(int[] px, int w, int h) {
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        int id = ids[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);

        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.setPixels(px, 0, w, 0, 0, w, h);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        bmp.recycle();
        return id;
    }

    public static int makeWhiteTex() {
        int[] px = new int[16];
        for (int i = 0; i < 16; i++) px[i] = 0xFFFFFFFF;
        return uploadTexture(px, 4, 4);
    }

    /** 1: Pochinok Warm Cream/Yellow Stucco House Wall with clean baseboard & plaster grain */
    public static int makeStuccoWarmTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int n = (smoothNoise(x, y, 8, 11) - 128) / 8 + (hash(x, y, 12) - 128) / 18;
                int r = 236 + n, g = 214 + n, b = 166 + n;
                if (y > S - 28) { r = 132 + n; g = 122 + n; b = 110 + n; } // stone plinth
                else if (y < 14 || (y > S - 34 && y <= S - 28)) { r = 248; g = 244; b = 236; } // white molding
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 2: Cape Town Coastal Sky-Blue Stucco House Wall with crisp white trim */
    public static int makeStuccoBlueTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int n = (smoothNoise(x, y, 8, 21) - 128) / 8 + (hash(x, y, 22) - 128) / 18;
                int r = 138 + n, g = 188 + n, b = 224 + n;
                if (y > S - 28) { r = 120 + n; g = 130 + n; b = 142 + n; }
                else if (y < 14 || (y > S - 34 && y <= S - 28)) { r = 246; g = 248; b = 252; }
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 3: Factory Ribbed Industrial Steel Wall */
    public static int makeFactorySteelTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int rib = (int) (Math.sin((x % 16) / 16.0 * Math.PI * 2.0) * 18);
                int n = (hash(x, y, 33) - 128) / 16;
                int r = 112 + rib + n, g = 122 + rib + n, b = 134 + rib + n;
                if (y > S - 24) {
                    boolean stripe = ((x + y) / 12) % 2 == 0;
                    r = stripe ? 218 : 44; g = stripe ? 168 : 46; b = stripe ? 28 : 50;
                }
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 4: Peak Villa Terracotta Brick Wall */
    public static int makeBrickVillaTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            int row = y / 16, by = y % 16;
            int off = (row % 2) * 16;
            for (int x = 0; x < S; x++) {
                int bx = (x + off) % 32, col = (x + off) / 32;
                if (by < 2 || bx < 2) {
                    int m = 212 + (hash(x, y, 41) - 128) / 14;
                    px[y * S + x] = rgb(m, m - 4, m - 10);
                } else {
                    int tint = (hash(col, row, 42) - 128) / 7;
                    int n = (hash(x, y, 43) - 128) / 14;
                    px[y * S + x] = rgb(176 + tint + n, 78 + tint / 2 + n, 62 + tint / 3 + n);
                }
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 5: Polished Hardwood Planks (2nd-floor decks & interior stairs) */
    public static int makeWoodFloorTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            int plank = y / 32, py = y % 32;
            for (int x = 0; x < S; x++) {
                int seamX = (x + plank * 73) % 128;
                if (py == 0 || seamX == 0) {
                    px[y * S + x] = rgb(78, 52, 32);
                } else {
                    int grain = (smoothNoise(x / 4, y * 2, 8, 51 + plank) - 128) / 6;
                    int tone = (hash(plank, 3, 52) - 128) / 10;
                    px[y * S + x] = rgb(172 + grain + tone, 122 + grain + tone, 76 + grain / 2 + tone);
                }
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 6: Clean Architectural Concrete (pillars, balconies, parapets, exterior stairs) */
    public static int makeConcreteTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int n = (smoothNoise(x, y, 12, 61) - 128) / 7 + (hash(x, y, 62) - 128) / 16;
                int v = 186 + n;
                if (x % 64 == 0 || y % 64 == 0) v -= 24;
                px[y * S + x] = rgb(v, v + 2, v + 5);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 7: Corrugated Orange-Red Shipping Container Steel */
    public static int makeContainerTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int rib = (int) (Math.cos((x % 12) / 12.0 * Math.PI * 2.0) * 22);
                int n = (hash(x, y, 71) - 128) / 14;
                int r = 198 + rib + n, g = 74 + rib / 2 + n, b = 42 + rib / 3 + n;
                if (x < 8 || x > S - 9 || y < 8 || y > S - 9) { r = 140; g = 50; b = 30; }
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 8: Free Fire Signature Glowing Icy-Cyan Hexagonal GLOO WALL Shield Texture! */
    public static int makeGlooHexTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                // Hexagonal crystal lattice + bright plasma rim
                int row = y / 22;
                int hx = (x + (row % 2) * 13) % 26;
                int hy = y % 22;
                int dx = Math.abs(hx - 13), dy = Math.abs(hy - 11);
                boolean edge = (dx > 10) || (dy > 8) || (dx + dy > 16);
                int n = (smoothNoise(x, y, 16, 81) - 128) / 5;
                int r = (edge ? 165 : 32) + n;
                int g = (edge ? 245 : 178) + n;
                int b = (edge ? 255 : 238) + n;
                if (y < 14 || y > S - 14) { r += 60; g += 50; b = 255; }
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 9: Lush Sunlit Bermuda Grass Terrain */
    public static int makeGrassTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int patch = (smoothNoise(x, y, 24, 91) - 128) / 5;
                int blade = (hash(x, y, 92) - 128) / 9;
                int r = 84 + patch + blade / 2;
                int g = 148 + patch + blade;
                int b = 58 + patch / 2 + blade / 3;
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 10: Paved Asphalt Road with Dashed Yellow Centerline & White Shoulder Stripes */
    public static int makeAsphaltTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                int grain = (hash(x, y, 101) - 128) / 11 + (smoothNoise(x, y, 16, 102) - 128) / 14;
                int r = 64 + grain, g = 67 + grain, b = 74 + grain;
                // White shoulder lines near x=14 and x=S-14
                if ((x >= 10 && x <= 16) || (x >= S - 17 && x <= S - 11)) {
                    r = 224 + grain; g = 226 + grain; b = 230 + grain;
                }
                // Dashed yellow highway centerline!
                if (x >= S / 2 - 4 && x <= S / 2 + 4 && (y % 64) < 38) {
                    r = 242 + grain; g = 194 + grain; b = 38 + grain;
                }
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }

    /** 11: Warm Terracotta / Slate Roof Terrace Tiles */
    public static int makeRoofTileTex() {
        int[] px = new int[S * S];
        for (int y = 0; y < S; y++) {
            int ty = y % 24;
            for (int x = 0; x < S; x++) {
                int wave = (int) (Math.sin((x % 20) / 20.0 * Math.PI) * 22);
                int n = (hash(x, y, 111) - 128) / 14;
                int r = 158 + wave + n, g = 82 + wave / 2 + n, b = 64 + wave / 3 + n;
                if (ty < 2) { r -= 32; g -= 22; b -= 18; }
                px[y * S + x] = rgb(r, g, b);
            }
        }
        return uploadTexture(px, S, S);
    }
}
