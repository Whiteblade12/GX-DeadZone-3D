package com.godex.gxfps;

/**
 * High-definition 256x256 procedural PBR-style textures for OpenGL ES 2.0.
 * RGB = surface albedo, Alpha = specular/metallic reflectivity mask (0..255).
 * Power-of-two (256x256) enables hardware trilinear mipmapping + GL_REPEAT.
 */
public class Textures {

    public static final int T = 256;

    /** 1=brick, 2=concrete, 3=steel, 4=tech, 5=crate wood, 6=sandbag, 7=lab/med, 8=hazard */
    public static final int[][] wall = new int[9][];
    /** 0=outpost tactical tarmac, 1=biolab clean hex-tile, 2=foundry steel-grate concrete */
    public static final int[][] floors = new int[3][];
    public static int[] ceil;
    public static int[] trim;

    private static boolean built;

    public static synchronized void build() {
        if (built) return;
        built = true;
        wall[1] = brick();
        wall[2] = concrete();
        wall[3] = steel();
        wall[4] = tech();
        wall[5] = wood();
        wall[6] = sandbag();
        wall[7] = medical();
        wall[8] = hazard();
        floors[0] = floorTarmac();
        floors[1] = floorLab();
        floors[2] = floorFoundry();
        ceil = ceiling();
        trim = trimBeam();
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    private static int pack(int r, int g, int b, int spec) {
        return (clamp(spec) << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static float hash(int x, int y, int seed) {
        int n = (x & 255) * 374761393 + (y & 255) * 668265263 + seed * 1442695041;
        n = (n ^ (n >>> 13)) * 1274126177;
        return ((n ^ (n >>> 16)) & 0x7FFFFFFF) / 2147483647.0f;
    }

    private static float vnoise(int x, int y, int cell, int seed) {
        int gx = x / cell, gy = y / cell;
        int period = T / cell;
        float fx = (x % cell) / (float) cell;
        float fy = (y % cell) / (float) cell;
        fx = fx * fx * (3f - 2f * fx);
        fy = fy * fy * (3f - 2f * fy);
        int gx0 = ((gx % period) + period) % period;
        int gy0 = ((gy % period) + period) % period;
        int gx1 = (gx0 + 1) % period;
        int gy1 = (gy0 + 1) % period;
        float a = hash(gx0, gy0, seed);
        float b = hash(gx1, gy0, seed);
        float c = hash(gx0, gy1, seed);
        float d = hash(gx1, gy1, seed);
        float ab = a + (b - a) * fx;
        float cd = c + (d - c) * fx;
        return ab + (cd - ab) * fy;
    }

    private static float fbm(int x, int y, int seed) {
        return vnoise(x, y, 32, seed) * 0.50f
                + vnoise(x, y, 16, seed + 17) * 0.30f
                + vnoise(x, y, 8, seed + 37) * 0.20f;
    }

    private static int[] brick() {
        int[] t = new int[T * T];
        int bh = 32, bw = 64;
        for (int y = 0; y < T; y++) {
            int row = y / bh;
            int by = y % bh;
            float grime = y > T - 48 ? (1f - (T - y) / 48f) * 0.38f : 0f;
            for (int x = 0; x < T; x++) {
                int ox = x + (row & 1) * (bw / 2);
                int bx = ox % bw;
                int bid = row * 19 + (ox / bw) * 7;
                float n = fbm(x, y, 11);
                if (by < 3 || bx < 3) {
                    int m = (int) (78 + n * 28);
                    t[y * T + x] = pack((int) (m * (1f - grime)), (int) ((m - 3) * (1f - grime)),
                            (int) ((m - 6) * (1f - grime)), 22);
                } else {
                    float tint = hash(bid, row, 5);
                    int r = (int) (132 + tint * 44 + (n - 0.5f) * 38);
                    int g = (int) (60 + tint * 24 + (n - 0.5f) * 24);
                    int b = (int) (48 + tint * 18 + (n - 0.5f) * 20);
                    float bevel = 1f;
                    if (by < 6 || bx < 6) bevel = 1.16f;
                    else if (by > bh - 4 || bx > bw - 4) bevel = 0.76f;
                    float f = bevel * (1f - grime);
                    t[y * T + x] = pack((int) (r * f), (int) (g * f), (int) (b * f), 52);
                }
            }
        }
        return t;
    }

    private static int[] concrete() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            int py = y % 128;
            for (int x = 0; x < T; x++) {
                int px = x % 128;
                float f = fbm(x, y, 23);
                float fine = hash(x, y, 29);
                int v = (int) (108 + (f - 0.5f) * 44 + (fine - 0.5f) * 16);
                int spec = 68;
                if (px < 3 || py < 3) {
                    v -= 38;
                    spec = 30;
                } else if (px < 6 || py < 6) {
                    v += 16;
                }
                // tie-rod holes on architectural concrete panels
                int hx = (px < 64) ? 20 : 108;
                int hy = (py < 64) ? 20 : 108;
                int d2 = (px - hx) * (px - hx) + (py - hy) * (py - hy);
                if (d2 < 20) {
                    v = d2 < 9 ? 42 : 76;
                    spec = 110;
                }
                // bottom subtle weathering + architectural accent stripe
                if (y > 188 && y < 202) {
                    t[y * T + x] = pack((int) (v * 0.45f), (int) (v * 0.62f), (int) (v * 0.78f), 130);
                } else {
                    t[y * T + x] = pack(v - 2, v, v + 5, spec);
                }
            }
        }
        return t;
    }

    private static int[] steel() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            float rib = (float) Math.sin((y % 32) / 32.0 * Math.PI);
            for (int x = 0; x < T; x++) {
                float brush = vnoise(x, y * 4, 16, 41) * 0.6f + hash(x, y, 43) * 0.4f;
                int base = (int) (74 + rib * 34 + (brush - 0.5f) * 20);
                int px = x % 128, py = y % 128;
                int spec = 185;
                if (px < 3 || py < 3 || px > 125 || py > 125) {
                    base = (px < 3 || py < 3) ? base + 26 : base - 28;
                    spec = 220;
                }
                // rivets along vertical seams
                if ((px == 10 || px == 118) && (y % 32 >= 13 && y % 32 <= 18)) {
                    base += 38;
                    spec = 240;
                }
                t[y * T + x] = pack(base - 6, base + 2, base + 12, spec);
            }
        }
        return t;
    }

    private static int[] tech() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            for (int x = 0; x < T; x++) {
                float f = fbm(x, y, 61);
                int r = (int) (34 + f * 18);
                int g = (int) (44 + f * 22);
                int b = (int) (58 + f * 26);
                int spec = 165;
                int px = x % 128, py = y % 128;
                if (px < 4 || py < 4) {
                    r = 18; g = 24; b = 32; spec = 80;
                } else if (px < 8 || py < 8) {
                    r += 24; g += 30; b += 38; spec = 215;
                }
                // recessed dark glass server vents
                if (px > 20 && px < 108 && py > 26 && py < 92) {
                    if ((py % 10) < 5) {
                        r = 14; g = 22; b = 30; spec = 230;
                    }
                }
                // glowing cyan status LED strip
                if (py >= 104 && py <= 110 && px > 18 && px < 110) {
                    if ((px / 14) % 2 == 0) {
                        r = 40; g = 225; b = 255; spec = 255;
                    } else {
                        r = 20; g = 85; b = 110; spec = 200;
                    }
                }
                t[y * T + x] = pack(r, g, b, spec);
            }
        }
        return t;
    }

    private static int[] wood() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            for (int x = 0; x < T; x++) {
                float grain = vnoise(x, y * 3, 16, 71) * 0.65f + hash(x, y, 73) * 0.35f;
                int r = (int) (118 + grain * 52);
                int g = (int) (82 + grain * 36);
                int b = (int) (46 + grain * 20);
                int px = x % 128, py = y % 128;
                float shade = 1f;
                int spec = 45;
                // crate outer frame + diagonal brace
                boolean frame = px < 14 || px > 114 || py < 14 || py > 114 || Math.abs(px - py) < 10;
                if (frame) {
                    r = (int) (96 + grain * 38);
                    g = (int) (66 + grain * 26);
                    b = (int) (38 + grain * 15);
                    if (px < 3 || py < 3) shade = 1.25f;
                    else if (px > 124 || py > 124) shade = 0.62f;
                } else if ((py % 24) < 2) {
                    shade = 0.58f;
                }
                // metal corner brackets
                if ((px < 20 || px > 108) && (py < 20 || py > 108)) {
                    r = 56; g = 60; b = 64; spec = 190; shade = 1f;
                }
                t[y * T + x] = pack((int) (r * shade), (int) (g * shade), (int) (b * shade), spec);
            }
        }
        return t;
    }

    private static int[] sandbag() {
        int[] t = new int[T * T];
        int sh = 32, sw = 85;
        for (int y = 0; y < T; y++) {
            int row = y / sh;
            int sy = y % sh;
            for (int x = 0; x < T; x++) {
                int ox = x + (row & 1) * 42;
                int sx = ox % sw;
                float f = fbm(x, y, 83);
                float weave = ((x + y) & 2) != 0 ? 0.04f : -0.04f;
                float ny = (sy - sh * 0.5f) / (sh * 0.5f);
                float nx = (sx - sw * 0.5f) / (sw * 0.5f);
                float pillow = Math.max(0.35f, 1.08f - (ny * ny * 0.55f + nx * nx * 0.25f));
                int r = (int) ((150 + f * 34) * (pillow + weave));
                int g = (int) ((134 + f * 30) * (pillow + weave));
                int b = (int) ((94 + f * 24) * (pillow + weave));
                if (sy < 2 || sx < 2) {
                    r = (int) (r * 0.55f); g = (int) (g * 0.55f); b = (int) (b * 0.55f);
                }
                t[y * T + x] = pack(r, g, b, 28);
            }
        }
        return t;
    }

    private static int[] medical() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            int ty = y % 64;
            for (int x = 0; x < T; x++) {
                int tx = x % 64;
                float n = fbm(x, y, 97) * 14f;
                int r = (int) (206 + n), g = (int) (216 + n), b = (int) (222 + n);
                int spec = 175;
                if (tx < 2 || ty < 2) {
                    r = 140; g = 154; b = 164; spec = 70;
                }
                // clean crimson/teal medical stripe across middle
                if (y >= 112 && y <= 144) {
                    r = 188; g = 32; b = 38; spec = 195;
                    // white cross emblem centered on tile
                    if ((Math.abs(x - 128) < 8 && Math.abs(y - 128) < 14)
                            || (Math.abs(x - 128) < 14 && Math.abs(y - 128) < 6)) {
                        r = 245; g = 248; b = 250; spec = 220;
                    }
                }
                t[y * T + x] = pack(r, g, b, spec);
            }
        }
        return t;
    }

    private static int[] hazard() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            for (int x = 0; x < T; x++) {
                float f = fbm(x, y, 109);
                int v = (int) (66 + f * 30);
                int r = v, g = v + 2, b = v + 6;
                int spec = 160;
                // top and bottom hazard chevron bands
                if ((y > 16 && y < 60) || (y > 196 && y < 240)) {
                    boolean yellow = (((x + y) / 20) & 1) == 0;
                    if (yellow) {
                        r = (int) (218 - f * 28);
                        g = (int) (168 - f * 24);
                        b = 22;
                        spec = 190;
                    } else {
                        r = 28; g = 28; b = 30; spec = 120;
                    }
                } else if (y % 64 < 3 || x % 128 < 3) {
                    r -= 24; g -= 24; b -= 24; spec = 90;
                }
                t[y * T + x] = pack(r, g, b, spec);
            }
        }
        return t;
    }

    private static int[] floorTarmac() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            for (int x = 0; x < T; x++) {
                float macro = fbm(x, y, 131);
                float grit = hash(x, y, 137);
                int v = (int) (52 + macro * 28 + (grit - 0.5f) * 16);
                // damp reflective patches on tarmac
                int spec = macro > 0.60f ? (int) (150 + (macro - 0.60f) * 240) : 55;
                if (macro > 0.60f) v = (int) (v * 0.82f);
                // subtle concrete slab expansion joints + yellow tactical lane ticks
                if (x < 3 || y < 3) {
                    v -= 18; spec = 25;
                } else if ((x > 8 && x < 14) && (y % 64 < 36)) {
                    t[y * T + x] = pack(168, 138, 42, 95);
                    continue;
                }
                t[y * T + x] = pack(v, v + 2, v + 6, spec);
            }
        }
        return t;
    }

    private static int[] floorLab() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            int ty = y % 64;
            for (int x = 0; x < T; x++) {
                int tx = x % 64;
                float f = fbm(x, y, 149);
                int r = (int) (58 + f * 20);
                int g = (int) (70 + f * 22);
                int b = (int) (82 + f * 24);
                int spec = 195;
                if (tx < 2 || ty < 2) {
                    r = 30; g = 42; b = 52; spec = 90;
                } else if (tx == 32 || ty == 32) {
                    r -= 8; g -= 6; b -= 4;
                }
                // subtle cyan corner markers
                if (tx >= 6 && tx <= 10 && ty >= 6 && ty <= 10) {
                    r = 45; g = 165; b = 195; spec = 240;
                }
                t[y * T + x] = pack(r, g, b, spec);
            }
        }
        return t;
    }

    private static int[] floorFoundry() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            for (int x = 0; x < T; x++) {
                float f = fbm(x, y, 163);
                int r = (int) (56 + f * 28);
                int g = (int) (50 + f * 22);
                int b = (int) (48 + f * 20);
                int spec = 125;
                // diamond-plate tread pattern
                int dx = x % 32, dy = y % 32;
                boolean treadA = dx >= 6 && dx <= 10 && dy >= 12 && dy <= 24;
                boolean treadB = dy >= 6 && dy <= 10 && dx >= 18 && dx <= 30;
                if (treadA || treadB) {
                    r += 24; g += 22; b += 22; spec = 215;
                }
                if (x % 128 < 3 || y % 128 < 3) {
                    r = 30; g = 26; b = 24; spec = 50;
                }
                t[y * T + x] = pack(r, g, b, spec);
            }
        }
        return t;
    }

    private static int[] ceiling() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            int py = y % 64;
            for (int x = 0; x < T; x++) {
                int px = x % 64;
                float f = fbm(x, y, 181);
                int v = (int) (46 + f * 18);
                int spec = 110;
                if (px < 4 || py < 4) {
                    v = 26; spec = 160;
                } else if (px < 7 || py < 7) {
                    v += 14; spec = 180;
                }
                t[y * T + x] = pack(v - 2, v, v + 5, spec);
            }
        }
        return t;
    }

    private static int[] trimBeam() {
        int[] t = new int[T * T];
        for (int y = 0; y < T; y++) {
            for (int x = 0; x < T; x++) {
                float f = fbm(x, y, 197);
                int v = (int) (48 + f * 22);
                int spec = 175;
                if (y < 8 || y > T - 8 || x % 64 < 4) {
                    v += 16; spec = 215;
                }
                t[y * T + x] = pack(v - 2, v, v + 4, spec);
            }
        }
        return t;
    }
}
