package com.godex.gxfps;

/**
 * GX DeadZone v8 "BHARAT" - procedural Indian monuments + street-food stall + coconut palm.
 *
 * Every landmark is modelled in a local frame: origin = centre of its flattened pad at ground level,
 * front faces +Z (the generator rotates it so the front looks at its host city), footprint W x D
 * matches LM_FOOT in tools/bake/gen_bharat.py. Colliders are returned in the same local frame and
 * rotated/instantiated by BigMap as invisible WallBoxes / FloorSlabs (tex -2).
 */
final class LandmarkMeshes {
    private LandmarkMeshes() {}

    // deco ids (BigMap.DECO_*), kept in sync with BigMap
    static final int TAJ = 12, INDIA_GATE = 13, QUTUB = 14, GATEWAY = 15, CHARMINAR = 16, GOLDEN_TEMPLE = 17,
            HAWA_MAHAL = 18, STATUE_UNITY = 19, ISRO = 20, GOPURAM = 21, STUPA = 22, JAGANNATH = 23, VICTORIA = 24,
            FOOD_STALL = 25, PALM = 26, FIRST = 12, LAST = 26;

    static final String[] TYPES = {"taj", "india_gate", "qutub", "gateway", "charminar", "golden_temple", "hawa_mahal",
            "statue_unity", "isro_rocket", "gopuram", "stupa", "jagannath", "victoria"};

    static int idForType(String t) {
        for (int i = 0; i < TYPES.length; i++) if (TYPES[i].equals(t)) return FIRST + i;
        return -1;
    }

    // palette
    private static final float[] MARBLE = {0.95f, 0.93f, 0.88f}, MARBLE_D = {0.80f, 0.78f, 0.74f},
            SAND = {0.70f, 0.34f, 0.22f}, SAND_L = {0.80f, 0.50f, 0.34f}, BUFF = {0.82f, 0.66f, 0.48f},
            DARK = {0.16f, 0.13f, 0.11f}, GOLD = {1.00f, 0.76f, 0.22f}, GOLD_D = {0.85f, 0.58f, 0.14f},
            WATER = {0.22f, 0.48f, 0.72f}, LAWN = {0.30f, 0.56f, 0.22f}, CYPRESS = {0.12f, 0.34f, 0.14f},
            PINK = {0.93f, 0.55f, 0.44f}, PINK_D = {0.80f, 0.42f, 0.34f}, BASALT = {0.80f, 0.70f, 0.52f},
            STONE = {0.56f, 0.55f, 0.52f}, CONCRETE = {0.62f, 0.62f, 0.60f}, ORANGE = {0.95f, 0.45f, 0.10f},
            WHITE = {0.97f, 0.97f, 0.97f}, WOOD = {0.52f, 0.32f, 0.16f}, SAFFRON = {1.0f, 0.55f, 0.12f},
            GREEN = {0.10f, 0.55f, 0.20f}, RED = {0.80f, 0.12f, 0.10f}, NAVY = {0.10f, 0.14f, 0.45f};

    private static void box(MeshBuilder mb, float cx, float y0, float cz, float sx, float sy, float sz, float[] c) {
        mb.addBox(cx, y0 + sy * 0.5f, cz, sx, sy, sz, c[0], c[1], c[2]);
    }

    private static void cyl(MeshBuilder mb, float cx, float y0, float cz, float r0, float r1, float h, int segs, float[] c) {
        mb.addCylinderY(cx, y0, cz, r0, r1, h, segs, c[0], c[1], c[2]);
    }

    /** Mughal onion dome with gold finial. */
    private static void onion(MeshBuilder mb, float cx, float y, float cz, float r, float h, float[] c, int segs) {
        float[] k = {0f, 0.08f, 0.26f, 0.48f, 0.68f, 0.84f, 0.95f, 1f};
        float[] rr = {0.80f, 0.98f, 1.07f, 1.0f, 0.76f, 0.42f, 0.14f, 0.02f};
        float[] ys = new float[k.length], rs = new float[k.length];
        for (int i = 0; i < k.length; i++) { ys[i] = y + k[i] * h; rs[i] = rr[i] * r; }
        float[][] cols = new float[k.length][];
        for (int i = 0; i < k.length; i++) { float s = 0.92f + 0.08f * k[i]; cols[i] = new float[]{c[0] * s, c[1] * s, c[2] * s}; }
        mb.addLoftY(cx, cz, ys, rs, rs, null, cols, segs, true);
        cyl(mb, cx, y + h, cz, r * 0.05f, r * 0.03f, h * 0.22f, 6, GOLD);
        mb.addEllipsoid(cx, y + h + h * 0.1f, cz, r * 0.08f, r * 0.08f, r * 0.08f, 5, 6, GOLD[0], GOLD[1], GOLD[2]);
    }

    /** Hemisphere dome. */
    private static void dome(MeshBuilder mb, float cx, float y, float cz, float r, float hScale, float[] c, int segs) {
        float[] ys = new float[7], rs = new float[7];
        for (int i = 0; i < 7; i++) {
            float a = (float) (i / 6.0 * Math.PI * 0.5);
            ys[i] = y + (float) Math.sin(a) * r * hScale;
            rs[i] = Math.max(0.02f, (float) Math.cos(a) * r);
        }
        mb.addLoftY(cx, cz, ys, rs, rs, null, new float[][]{c}, segs, true);
    }

    /** Small domed kiosk (chhatri) on four pillars. */
    private static void chhatri(MeshBuilder mb, float cx, float y, float cz, float r, float[] col, float[] domeCol) {
        float p = r * 0.75f, ph = r * 1.4f;
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -p : p, sz = (i & 2) == 0 ? -p : p;
            box(mb, cx + sx, y, cz + sz, r * 0.22f, ph, r * 0.22f, col);
        }
        box(mb, cx, y + ph, cz, r * 2.1f, r * 0.22f, r * 2.1f, col);
        onion(mb, cx, y + ph + r * 0.22f, cz, r * 0.95f, r * 1.5f, domeCol, 12);
    }

    /** Tapered minaret with balconies and a chhatri crown. */
    private static void minaret(MeshBuilder mb, float cx, float cz, float y0, float h, float r, float[] c) {
        int seg = 3;
        float y = y0;
        for (int s = 0; s < seg; s++) {
            float hh = h / seg, ra = r * (1f - s * 0.12f), rb = r * (1f - (s + 1) * 0.12f);
            cyl(mb, cx, y, cz, ra, rb, hh, 14, c);
            box(mb, cx, y + hh - 0.12f, cz, rb * 2.9f, 0.28f, rb * 2.9f, c);     // balcony
            cyl(mb, cx, y + hh - 0.5f, cz, rb * 1.35f, rb * 1.45f, 0.38f, 14, MARBLE_D);
            y += hh;
        }
        chhatri(mb, cx, y, cz, r * 1.05f, c, c);
    }

    /** Dark pointed-arch recess on a +Z/-Z face (frame + recess). */
    private static void archZ(MeshBuilder mb, float cx, float y0, float z, float w, float h, float dir, float[] frame) {
        box(mb, cx, y0, z + dir * 0.18f, w + 1.2f, h + 1.2f, 0.36f, frame);
        box(mb, cx, y0, z + dir * 0.40f, w, h * 0.78f, 0.12f, DARK);
        for (int i = 0; i < 4; i++) {          // stepped pointed top
            float t = (i + 1) / 5f;
            box(mb, cx, y0 + h * 0.78f + i * h * 0.055f, z + dir * 0.40f, w * (1f - t * 0.95f), h * 0.055f, 0.12f, DARK);
        }
    }

    private static void archX(MeshBuilder mb, float x, float y0, float cz, float w, float h, float dir, float[] frame) {
        box(mb, x + dir * 0.18f, y0, cz, 0.36f, h + 1.2f, w + 1.2f, frame);
        box(mb, x + dir * 0.40f, y0, cz, 0.12f, h * 0.78f, w, DARK);
        for (int i = 0; i < 4; i++) {
            float t = (i + 1) / 5f;
            box(mb, x + dir * 0.40f, y0 + h * 0.78f + i * h * 0.055f, cz, 0.12f, h * 0.055f, w * (1f - t * 0.95f), DARK);
        }
    }

    private static void cypressRow(MeshBuilder mb, float x, float z0, float z1, float step) {
        for (float z = z0; z <= z1; z += step) {
            cyl(mb, x, 0f, z, 0.08f, 0.08f, 0.6f, 5, WOOD);
            float[] ys = {0.5f, 1.4f, 2.8f, 4.2f, 5.0f};
            float[] rs = {0.42f, 0.58f, 0.46f, 0.24f, 0.02f};
            mb.addLoftY(x, z, ys, rs, rs, null, new float[][]{CYPRESS}, 8, true);
        }
    }

    // ================================================================ builders
    static MeshBuilder.Mesh build(int id) {
        MeshBuilder mb = new MeshBuilder();
        switch (id) {
            case TAJ: taj(mb); break;
            case INDIA_GATE: indiaGate(mb); break;
            case QUTUB: qutub(mb); break;
            case GATEWAY: gateway(mb); break;
            case CHARMINAR: charminar(mb); break;
            case GOLDEN_TEMPLE: goldenTemple(mb); break;
            case HAWA_MAHAL: hawaMahal(mb); break;
            case STATUE_UNITY: statuePedestal(mb); break;
            case ISRO: isro(mb); break;
            case GOPURAM: gopuram(mb); break;
            case STUPA: stupa(mb); break;
            case JAGANNATH: jagannath(mb); break;
            case VICTORIA: victoria(mb); break;
            case FOOD_STALL: foodStall(mb); break;
            case PALM: palm(mb); break;
            default: return null;
        }
        return mb.build();
    }

    // TAJ MAHAL - 46 x 58, mausoleum at the back (-Z), charbagh garden + water channel, great gate at the front.
    private static void taj(MeshBuilder mb) {
        box(mb, 0, -0.6f, 0, 46, 0.95f, 58, SAND);                       // red sandstone base platform
        box(mb, -12.5f, 0.35f, 13, 19, 0.12f, 26, LAWN);
        box(mb, 12.5f, 0.35f, 13, 19, 0.12f, 26, LAWN);
        box(mb, 0, 0.35f, 13, 3.4f, 0.14f, 27, MARBLE_D);                 // walkway
        box(mb, 0, 0.36f, 13, 2.2f, 0.16f, 26, WATER);                    // reflecting pool
        box(mb, 0, 0.35f, 13, 22, 0.13f, 3.2f, MARBLE_D);                 // cross walk
        box(mb, 0, 0.36f, 13, 3.6f, 0.4f, 3.6f, MARBLE);                  // central tank
        box(mb, 0, 0.42f, 13, 2.8f, 0.4f, 2.8f, WATER);
        cypressRow(mb, -6.2f, 3f, 24f, 3.4f);
        cypressRow(mb, 6.2f, 3f, 24f, 3.4f);
        cypressRow(mb, -18.5f, 3f, 24f, 4.2f);
        cypressRow(mb, 18.5f, 3f, 24f, 4.2f);
        // marble plinth (two steps: 0.35 -> 0.9 -> 1.6)
        box(mb, 0, 0.35f, -12, 31, 0.55f, 31, MARBLE_D);
        box(mb, 0, 0.9f, -12, 30, 0.55f, 30, MARBLE);
        float y = 1.45f, cz = -12f;
        // main mausoleum with chamfered corners
        box(mb, 0, y, cz, 18, 12, 14, MARBLE);
        box(mb, 0, y, cz, 14, 12, 18, MARBLE);
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -7.6f : 7.6f, sz = (i & 2) == 0 ? -7.6f : 7.6f;
            cyl(mb, sx, y, cz + sz, 2.0f, 2.0f, 12, 8, MARBLE);
            cyl(mb, sx, y + 12, cz + sz, 0.25f, 0.2f, 1.6f, 6, MARBLE);   // corner pinnacles
        }
        archZ(mb, 0, y + 1f, cz + 9f, 5.2f, 8.4f, 1f, MARBLE_D);
        archZ(mb, 0, y + 1f, cz - 9f, 5.2f, 8.4f, -1f, MARBLE_D);
        archX(mb, 9f, y + 1f, cz, 5.2f, 8.4f, 1f, MARBLE_D);
        archX(mb, -9f, y + 1f, cz, 5.2f, 8.4f, -1f, MARBLE_D);
        box(mb, 0, y + 1.2f, cz + 9.55f, 1.6f, 3.2f, 0.06f, GOLD_D);              // inner doorway glow
        for (int s = -1; s <= 1; s += 2) {                                  // small side arches
            archZ(mb, s * 5.6f, y + 1.2f, cz + 7f, 2.2f, 3.6f, 1f, MARBLE);
            archZ(mb, s * 5.6f, y + 6.2f, cz + 7f, 2.2f, 3.6f, 1f, MARBLE);
        }
        box(mb, 0, y + 12, cz, 18.4f, 0.5f, 14.4f, MARBLE_D);              // cornice
        box(mb, 0, y + 12, cz, 14.4f, 0.5f, 18.4f, MARBLE_D);
        cyl(mb, 0, y + 12.5f, cz, 5.4f, 5.4f, 3.2f, 24, MARBLE);           // drum
        onion(mb, 0, y + 15.7f, cz, 6.8f, 12.5f, MARBLE, 28);              // the great dome
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -5.6f : 5.6f, sz = (i & 2) == 0 ? -5.6f : 5.6f;
            chhatri(mb, sx, y + 12.5f, cz + sz, 1.9f, MARBLE, MARBLE);
        }
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -14f : 14f, sz = (i & 2) == 0 ? -14f : 14f;
            minaret(mb, sx, cz + sz, 1.45f, 22f, 1.05f, MARBLE);
        }
        // mosque + jawab in red sandstone at the sides
        for (int s = -1; s <= 1; s += 2) {
            box(mb, s * 19.5f, 0.35f, -12, 6, 6, 14, SAND);
            for (int k = -1; k <= 1; k++) dome(mb, s * 19.5f, 6.35f, -12 + k * 4.2f, 1.9f, 1.15f, MARBLE, 12);
        }
        // great gate (darwaza) at the front edge
        float gz = 27f;
        box(mb, -5.3f, 0.35f, gz, 3.6f, 10, 3.6f, SAND);
        box(mb, 5.3f, 0.35f, gz, 3.6f, 10, 3.6f, SAND);
        box(mb, 0, 6.6f, gz, 7.2f, 3.75f, 3.6f, SAND);
        box(mb, 0, 0.35f, gz + 1.85f, 5.6f, 6.3f, 0.12f, DARK);
        for (int k = -2; k <= 2; k++) chhatri(mb, k * 2.6f, 10.35f, gz, 0.7f, MARBLE, MARBLE);
        for (int s = -1; s <= 1; s += 2) cyl(mb, s * 7.4f, 0.35f, gz, 0.7f, 0.6f, 11, 10, SAND_L);
    }

    // INDIA GATE - 18 x 12
    private static void indiaGate(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 18, 0.85f, 12, STONE);
        box(mb, -5.6f, 0.35f, 0, 5f, 15.5f, 4.4f, BUFF);
        box(mb, 5.6f, 0.35f, 0, 5f, 15.5f, 4.4f, BUFF);
        box(mb, 0, 11.4f, 0, 16.2f, 5.2f, 4.4f, BUFF);
        box(mb, 0, 16.6f, 0, 17f, 0.7f, 5.0f, SAND_L);                     // cornice
        box(mb, 0, 17.3f, 0, 13.5f, 2.0f, 3.6f, BUFF);
        box(mb, 0, 19.3f, 0, 9f, 1.2f, 3.0f, BUFF);
        dome(mb, 0, 20.5f, 0, 2.4f, 0.45f, BUFF, 16);
        for (int s = -1; s <= 1; s += 2) {
            box(mb, s * 3.15f, 0.35f, 0, 0.3f, 11, 4.6f, SAND_L);          // arch reveal
            box(mb, s * 5.6f, 3.0f, 2.25f, 1.6f, 4f, 0.15f, DARK);          // small side arch
            box(mb, s * 5.6f, 3.0f, -2.25f, 1.6f, 4f, 0.15f, DARK);
        }
        box(mb, 0, 13.0f, 2.25f, 9f, 1.4f, 0.1f, SAND_L);                   // inscription band
        // Amar Jawan Jyoti in front
        box(mb, 0, 0.35f, 4.8f, 1.6f, 0.9f, 1.6f, DARK);
        cyl(mb, 0, 1.25f, 4.8f, 0.12f, 0.02f, 0.6f, 6, ORANGE);
    }

    // QUTUB MINAR - 12 x 12, 5 fluted storeys
    private static void qutub(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 12, 0.85f, 12, SAND_L);
        float y = 0.35f, r = 3.0f;
        float[] hs = {8.5f, 7f, 6f, 4.5f, 4f};
        for (int s = 0; s < 5; s++) {
            float rt = r * 0.84f;
            float[] col = s >= 3 ? MARBLE : (s % 2 == 0 ? SAND : SAND_L);
            int segs = 24;
            float[] ys = {y, y + hs[s]};
            float[] rx = {r, rt};
            mb.addLoftY(0, 0, ys, rx, rx, null, new float[][]{col}, segs, false);
            for (int f = 0; f < 12; f++) {                                      // flutes
                double a = f * Math.PI * 2 / 12;
                float fx = (float) Math.cos(a) * (r + rt) * 0.5f, fz = (float) Math.sin(a) * (r + rt) * 0.5f;
                cyl(mb, fx, y, fz, r * 0.17f, rt * 0.17f, hs[s], 6, col);
            }
            y += hs[s];
            cyl(mb, 0, y - 0.15f, 0, rt * 1.35f, rt * 1.35f, 0.35f, 20, SAND_L);   // balcony
            cyl(mb, 0, y + 0.2f, 0, rt * 1.3f, rt * 1.3f, 0.45f, 20, STONE);
            r = rt * 0.96f;
        }
        dome(mb, 0, y, 0, r * 0.9f, 1.0f, SAND_L, 14);
        cyl(mb, 0, y + r * 0.8f, 0, 0.1f, 0.06f, 1.2f, 6, GOLD);
    }

    // GATEWAY OF INDIA - 22 x 14
    private static void gateway(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 22, 0.85f, 14, STONE);
        box(mb, -6.6f, 0.35f, 0, 6.8f, 14, 9, BASALT);
        box(mb, 6.6f, 0.35f, 0, 6.8f, 14, 9, BASALT);
        box(mb, 0, 10.4f, 0, 6.4f, 3.95f, 9, BASALT);
        archZ(mb, 0, 0.35f, 4.5f, 6.0f, 9.6f, 1f, BASALT);
        archZ(mb, 0, 0.35f, -4.5f, 6.0f, 9.6f, -1f, BASALT);
        for (int s = -1; s <= 1; s += 2) {
            archZ(mb, s * 6.6f, 1.2f, 4.5f, 2.6f, 5f, 1f, BASALT);
            archX(mb, s * 10f, 1.2f, 0, 2.6f, 5f, s, BASALT);
        }
        box(mb, 0, 14.35f, 0, 20.6f, 0.6f, 9.6f, SAND_L);
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -9.2f : 9.2f, sz = (i & 2) == 0 ? -3.8f : 3.8f;
            cyl(mb, sx, 14.9f, sz, 1.2f, 1.1f, 4.4f, 12, BASALT);
            onion(mb, sx, 19.3f, sz, 1.25f, 2.4f, BASALT, 12);
        }
        dome(mb, 0, 14.9f, 0, 3.4f, 0.75f, BASALT, 18);
        cyl(mb, 0, 17.4f, 0, 0.12f, 0.05f, 1.4f, 6, GOLD);
    }

    // CHARMINAR - 18 x 18, four arches + four minarets (walk-through)
    private static void charminar(MeshBuilder mb) {
        float[] C = {0.88f, 0.82f, 0.70f};
        box(mb, 0, -0.5f, 0, 18, 0.85f, 18, STONE);
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -5.2f : 5.2f, sz = (i & 2) == 0 ? -5.2f : 5.2f;
            box(mb, sx, 0.35f, sz, 3.6f, 14, 3.6f, C);
        }
        box(mb, 0, 10.0f, 0, 14, 4.35f, 14, C);                               // over the arches
        for (int d = 0; d < 4; d++) {                                          // arch voids (dark soffit)
            if (d < 2) box(mb, 0, 9.6f, (d == 0 ? 1 : -1) * 7.02f, 6.8f, 0.6f, 0.06f, DARK);
            else box(mb, (d == 2 ? 1 : -1) * 7.02f, 9.6f, 0, 0.06f, 0.6f, 6.8f, DARK);
        }
        box(mb, 0, 14.35f, 0, 15f, 0.5f, 15f, MARBLE_D);
        box(mb, 0, 14.85f, 0, 13f, 3.2f, 13f, C);                             // gallery storeys
        for (int k = -2; k <= 2; k++) {
            box(mb, k * 2.4f, 15.3f, 6.55f, 1.4f, 2f, 0.1f, DARK);
            box(mb, k * 2.4f, 15.3f, -6.55f, 1.4f, 2f, 0.1f, DARK);
            box(mb, 6.55f, 15.3f, k * 2.4f, 0.1f, 2f, 1.4f, DARK);
            box(mb, -6.55f, 15.3f, k * 2.4f, 0.1f, 2f, 1.4f, DARK);
        }
        box(mb, 0, 18.05f, 0, 13.6f, 0.4f, 13.6f, MARBLE_D);
        dome(mb, 0, 18.45f, 0, 2.6f, 0.8f, C, 14);
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -6.9f : 6.9f, sz = (i & 2) == 0 ? -6.9f : 6.9f;
            float y = 0.35f;
            for (int s = 0; s < 4; s++) {
                float h = s == 0 ? 14f : 4.5f, r = 1.25f - s * 0.12f;
                cyl(mb, sx, y, sz, r, r, h, 12, C);
                y += h;
                cyl(mb, sx, y - 0.2f, sz, r * 1.6f, r * 1.6f, 0.45f, 12, MARBLE_D);
            }
            onion(mb, sx, y + 0.25f, sz, 1.2f, 2.6f, C, 12);
        }
    }

    // GOLDEN TEMPLE (Harmandir Sahib) - 34 x 34 sarovar with central gilded shrine and causeway
    private static void goldenTemple(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 34, 0.85f, 34, MARBLE);                          // parikrama
        box(mb, 0, 0.30f, 0, 28, 0.1f, 28, WATER);                            // sarovar
        box(mb, 0, 0.30f, 8.5f, 3.4f, 0.3f, 11, MARBLE);                       // causeway to the shrine
        for (int k = 0; k < 9; k++) {                                           // causeway lamps
            float z = 3.6f + k * 1.3f;
            cyl(mb, -1.6f, 0.6f, z, 0.07f, 0.07f, 1.2f, 5, GOLD);
            cyl(mb, 1.6f, 0.6f, z, 0.07f, 0.07f, 1.2f, 5, GOLD);
        }
        box(mb, 0, 0.30f, 0, 8.6f, 0.6f, 8.6f, MARBLE);                        // shrine plinth
        box(mb, 0, 0.9f, 0, 7.4f, 3.2f, 7.4f, MARBLE);                         // marble lower storey
        for (int k = -1; k <= 1; k++) {
            box(mb, k * 2.2f, 1.2f, 3.75f, 1.3f, 2.3f, 0.1f, GOLD_D);
            box(mb, k * 2.2f, 1.2f, -3.75f, 1.3f, 2.3f, 0.1f, GOLD_D);
            box(mb, 3.75f, 1.2f, k * 2.2f, 0.1f, 2.3f, 1.3f, GOLD_D);
            box(mb, -3.75f, 1.2f, k * 2.2f, 0.1f, 2.3f, 1.3f, GOLD_D);
        }
        box(mb, 0, 4.1f, 0, 7.6f, 3.0f, 7.6f, GOLD);                            // gilded upper storey
        box(mb, 0, 7.1f, 0, 8.0f, 0.4f, 8.0f, GOLD_D);
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -3.4f : 3.4f, sz = (i & 2) == 0 ? -3.4f : 3.4f;
            chhatri(mb, sx, 7.5f, sz, 0.8f, GOLD, GOLD);
        }
        cyl(mb, 0, 7.5f, 0, 2.6f, 2.6f, 1.0f, 20, GOLD);
        onion(mb, 0, 8.5f, 0, 3.2f, 5.2f, GOLD, 24);
        // Akal Takht + clock tower gate on the edges
        box(mb, 0, 0.35f, -15.5f, 10, 7, 3, MARBLE);
        onion(mb, 0, 7.35f, -15.5f, 1.8f, 2.8f, GOLD, 14);
        box(mb, -4.5f, 0.35f, 15.5f, 3, 8, 3, MARBLE);
        box(mb, 4.5f, 0.35f, 15.5f, 3, 8, 3, MARBLE);
        box(mb, 0, 5.5f, 15.5f, 6, 2.85f, 3, MARBLE);
        chhatri(mb, -4.5f, 8.35f, 15.5f, 0.9f, MARBLE, GOLD);
        chhatri(mb, 4.5f, 8.35f, 15.5f, 0.9f, MARBLE, GOLD);
        // Nishan Sahib flag poles
        for (int s = -1; s <= 1; s += 2) {
            cyl(mb, s * 13f, 0.35f, -13f, 0.12f, 0.08f, 14, 6, GOLD);
            box(mb, s * 13f + 0.9f, 12.4f, -13f, 1.7f, 1.0f, 0.04f, SAFFRON);
        }
    }

    // HAWA MAHAL - 28 x 12, five-tier pink honeycomb facade facing +Z
    private static void hawaMahal(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 28, 0.85f, 12, SAND_L);
        float[] ws = {27f, 24f, 19f, 13f, 7.5f};
        float y = 0.35f;
        for (int t = 0; t < 5; t++) {
            float w = ws[t], d = 6f - t * 0.6f, h = t == 0 ? 5f : 3.6f;
            box(mb, 0, y, -1.5f, w, h, d, PINK);
            int n = Math.max(2, (int) (w / 1.9f));
            for (int k = 0; k < n; k++) {
                float x = -w * 0.5f + (k + 0.5f) * w / n;
                float zf = -1.5f + d * 0.5f;
                box(mb, x, y + 0.5f, zf + 0.35f, 1.35f, h - 1.1f, 0.7f, (k & 1) == 0 ? PINK : PINK_D);   // jharokha
                box(mb, x, y + 0.9f, zf + 0.72f, 0.75f, h - 2.0f, 0.06f, DARK);
                box(mb, x, y + h - 0.6f, zf + 0.35f, 1.5f, 0.25f, 0.85f, MARBLE);
                dome(mb, x, y + h - 0.35f, zf + 0.35f, 0.55f, 0.9f, PINK, 8);
            }
            y += h;
        }
        for (int s = -1; s <= 1; s += 2) dome(mb, s * 2.2f, y, -1.5f, 0.9f, 1.1f, MARBLE, 10);
        onion(mb, 0, y, -1.5f, 1.0f, 1.8f, PINK, 10);
    }

    // STATUE OF UNITY pedestal - 24 x 24 (the bronze statue itself is drawn as a giant soldier)
    private static void statuePedestal(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 24, 0.85f, 24, STONE);
        box(mb, 0, 0.35f, 0, 20, 2.0f, 20, CONCRETE);
        box(mb, 0, 2.35f, 0, 14, 3.0f, 14, STONE);
        box(mb, 0, 5.35f, 0, 9, 5.0f, 9, new float[]{0.45f, 0.42f, 0.38f});
        box(mb, 0, 10.35f, 0, 10, 0.5f, 10, CONCRETE);
        for (int k = 0; k < 6; k++) box(mb, 0, 0.35f + k * 0.33f, 10.4f + k * -0.3f, 6, 0.33f, 1.2f, CONCRETE);  // steps
        // tricolour bunting poles
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -10.5f : 10.5f, sz = (i & 2) == 0 ? -10.5f : 10.5f;
            cyl(mb, sx, 0.35f, sz, 0.1f, 0.08f, 8, 6, WHITE);
            box(mb, sx + 0.8f, 6.9f, sz, 1.5f, 0.33f, 0.04f, SAFFRON);
            box(mb, sx + 0.8f, 6.57f, sz, 1.5f, 0.33f, 0.04f, WHITE);
            box(mb, sx + 0.8f, 6.24f, sz, 1.5f, 0.33f, 0.04f, GREEN);
        }
    }

    // ISRO LAUNCH PAD - 24 x 24, launch umbilical tower + PSLV-style rocket
    private static void isro(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 24, 0.9f, 24, CONCRETE);
        box(mb, 2, 0.30f, 0, 8, 0.12f, 14, DARK);                               // flame trench
        // tower lattice
        float tx = -6.5f;
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -1.8f : 1.8f, sz = (i & 2) == 0 ? -1.8f : 1.8f;
            box(mb, tx + sx, 0.4f, sz, 0.4f, 34, 0.4f, ORANGE);
        }
        for (float y = 2f; y < 34f; y += 3f) {
            box(mb, tx, y, -1.8f, 3.8f, 0.3f, 0.3f, STONE);
            box(mb, tx, y, 1.8f, 3.8f, 0.3f, 0.3f, STONE);
            box(mb, tx - 1.8f, y, 0, 0.3f, 0.3f, 3.8f, STONE);
            box(mb, tx + 1.8f, y, 0, 0.3f, 0.3f, 3.8f, STONE);
        }
        for (float y = 8f; y < 32f; y += 8f) box(mb, tx + 3.5f, y, 0, 3.4f, 0.4f, 0.8f, STONE);   // umbilical arms
        box(mb, tx, 34.4f, 0, 4.6f, 1.2f, 4.6f, ORANGE);
        cyl(mb, tx, 35.6f, 0, 0.08f, 0.04f, 4, 4, STONE);                        // lightning mast
        // rocket
        float rx = 2f;
        box(mb, rx, 0.4f, 0, 5, 1.2f, 5, STONE);                                  // launch mount
        float y = 1.6f;
        cyl(mb, rx, y, 0, 1.45f, 1.45f, 12, 18, WHITE);
        cyl(mb, rx, y + 3f, 0, 1.47f, 1.47f, 0.8f, 18, ORANGE);
        cyl(mb, rx, y + 12f, 0, 1.3f, 1.3f, 8, 18, WHITE);
        cyl(mb, rx, y + 15f, 0, 1.32f, 1.32f, 0.5f, 18, NAVY);
        cyl(mb, rx, y + 20f, 0, 1.55f, 1.55f, 5, 18, WHITE);                     // payload fairing
        cyl(mb, rx, y + 25f, 0, 1.55f, 0.05f, 3.2f, 18, WHITE);
        for (int i = 0; i < 6; i++) {                                              // strap-on boosters
            double a = i * Math.PI / 3;
            float bx = rx + (float) Math.cos(a) * 2.0f, bz = (float) Math.sin(a) * 2.0f;
            cyl(mb, bx, y, bz, 0.5f, 0.5f, 8.5f, 10, WHITE);
            cyl(mb, bx, y + 8.5f, bz, 0.5f, 0.05f, 1.2f, 10, ORANGE);
        }
        box(mb, rx, y + 6f, 1.48f, 0.9f, 2.6f, 0.04f, SAFFRON);                     // flag decal
        box(mb, rx, y + 5.1f, 1.48f, 0.9f, 0.9f, 0.04f, GREEN);
        // control blockhouse
        box(mb, 8.5f, 0.4f, 8, 5, 3, 5, CONCRETE);
        box(mb, 8.5f, 1.6f, 10.55f, 3.6f, 0.8f, 0.06f, DARK);
    }

    // MEENAKSHI TEMPLE GOPURAM - 20 x 20, tiered polychrome tower with walk-through gate
    private static void gopuram(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 20, 0.85f, 20, STONE);
        float[][] cols = {{0.85f, 0.62f, 0.32f}, {0.80f, 0.30f, 0.25f}, {0.30f, 0.55f, 0.75f}, {0.92f, 0.78f, 0.35f}, {0.35f, 0.62f, 0.38f}};
        box(mb, -5.2f, 0.35f, 0, 5.6f, 6.5f, 10, STONE);                            // granite base with passage
        box(mb, 5.2f, 0.35f, 0, 5.6f, 6.5f, 10, STONE);
        box(mb, 0, 4.85f, 0, 4.8f, 2.0f, 10, STONE);
        float y = 6.85f, w = 16f, d = 10f;
        for (int t = 0; t < 9; t++) {
            float h = 2.1f;
            float[] c = cols[t % cols.length];
            box(mb, 0, y, 0, w, h, d, c);
            box(mb, 0, y + h - 0.25f, 0, w + 0.6f, 0.3f, d + 0.6f, MARBLE);           // cornice
            int n = Math.max(1, (int) (w / 2.2f));
            for (int k = 0; k < n; k++) {                                            // sculpted niches
                float x = -w * 0.5f + (k + 0.5f) * w / n;
                float[] cc = cols[(t + k + 2) % cols.length];
                box(mb, x, y + 0.3f, d * 0.5f + 0.18f, 0.9f, h - 0.8f, 0.36f, cc);
                box(mb, x, y + 0.3f, -d * 0.5f - 0.18f, 0.9f, h - 0.8f, 0.36f, cc);
            }
            box(mb, 0, y + 0.4f, d * 0.5f + 0.05f, 1.2f, h - 0.9f, 0.1f, DARK);
            y += h; w *= 0.88f; d *= 0.9f;
        }
        mb.addCylinderX(-w * 0.6f, y + 1.0f, 0, 1.4f, w * 1.2f, 14, cols[1][0], cols[1][1], cols[1][2]);   // barrel-vault crown
        for (int k = -2; k <= 2; k++) {
            float kx = k * w * 0.22f;
            cyl(mb, kx, y + 2.2f, 0, 0.28f, 0.1f, 1.3f, 8, GOLD);                     // kalasams
        }
    }

    // SHANTI STUPA (Leh) - 20 x 20
    private static void stupa(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 20, 0.85f, 20, MARBLE_D);
        box(mb, 0, 0.35f, 0, 18, 2.4f, 18, WHITE);
        box(mb, 0, 2.75f, 0, 13, 2.4f, 13, WHITE);
        for (int k = 0; k < 7; k++) box(mb, 0, 0.35f + k * 0.34f, 9.3f - k * 0.0f + 0.6f, 3.4f, 0.34f, 1.2f - k * 0.0f, MARBLE_D);
        box(mb, 0, 5.15f, 0, 12, 0.4f, 12, new float[]{0.85f, 0.2f, 0.15f});
        cyl(mb, 0, 5.55f, 0, 5.4f, 5.4f, 1.0f, 28, WHITE);
        dome(mb, 0, 6.55f, 0, 5.4f, 0.95f, WHITE, 28);
        box(mb, 0, 6.6f, 5.15f, 2.2f, 2.8f, 0.5f, GOLD);                            // golden Buddha niche
        mb.addEllipsoid(0, 8.3f, 5.45f, 0.5f, 0.6f, 0.25f, 6, 8, GOLD_D[0], GOLD_D[1], GOLD_D[2]);
        box(mb, 0, 11.6f, 0, 2.2f, 1.0f, 2.2f, WHITE);
        cyl(mb, 0, 12.6f, 0, 0.6f, 0.3f, 3.5f, 10, GOLD);
        for (int k = 0; k < 5; k++) cyl(mb, 0, 12.8f + k * 0.65f, 0, 0.75f - k * 0.08f, 0.6f - k * 0.08f, 0.18f, 10, GOLD_D);
        cyl(mb, 0, 16.1f, 0, 0.9f, 0.05f, 0.7f, 10, GOLD);
        // prayer flag lines
        float[][] pf = {{0.1f, 0.3f, 0.9f}, {1f, 1f, 1f}, {0.85f, 0.12f, 0.1f}, {0.1f, 0.6f, 0.2f}, {1f, 0.85f, 0.1f}};
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -9.5f : 9.5f, sz = (i & 2) == 0 ? -9.5f : 9.5f;
            cyl(mb, sx, 0.35f, sz, 0.06f, 0.05f, 6, 5, WOOD);
            for (int k = 0; k < 10; k++) {
                float t = (k + 0.5f) / 10f;
                float fx = sx * (1f - t * 0.8f), fz = sz * (1f - t * 0.8f), fy = 6f + t * 6.5f;
                float[] c = pf[k % 5];
                box(mb, fx, fy - 0.5f, fz, 0.5f, 0.45f, 0.04f, c);
            }
        }
    }

    // JAGANNATH TEMPLE (Puri) - 20 x 20, Kalinga rekha deul + jagamohana
    private static void jagannath(MeshBuilder mb) {
        float[] C = {0.94f, 0.90f, 0.82f}, Cd = {0.84f, 0.78f, 0.68f};
        box(mb, 0, -0.5f, 0, 20, 0.85f, 20, SAND_L);
        box(mb, 0, 0.35f, -3, 10, 7, 10, C);
        float[] ys = {7.35f, 11f, 15f, 19f, 22f, 24f, 25f};
        float[] rs = {6.6f, 6.4f, 5.9f, 5.0f, 3.9f, 2.9f, 2.4f};
        float[][] cols = {C, Cd, C, Cd, C, Cd, C};
        mb.addLoftY(0, -3, ys, rs, rs, null, cols, 8, false);                      // curvilinear shikhara
        for (int r = 0; r < 4; r++) {                                               // vertical ribs (pagas)
            double a = r * Math.PI / 2 + Math.PI / 8;
            float ox = (float) Math.cos(a) * 4.6f, oz = (float) Math.sin(a) * 4.6f;
            cyl(mb, ox, 7.35f, -3 + oz, 1.1f, 0.4f, 16.5f, 6, Cd);
        }
        cyl(mb, 0, 25f, -3, 3.4f, 3.4f, 0.9f, 20, Cd);                             // amalaka
        cyl(mb, 0, 25.9f, -3, 1.0f, 0.4f, 1.4f, 10, GOLD);                          // kalasa
        cyl(mb, 0, 27.3f, -3, 0.5f, 0.5f, 0.12f, 12, NAVY);                         // Nilachakra
        cyl(mb, 0, 27.4f, -3, 0.05f, 0.05f, 3.2f, 4, WOOD);
        box(mb, 0.7f, 29.4f, -3, 1.4f, 0.8f, 0.03f, RED);                           // patitapabana flag
        // jagamohana (porch) with stepped pyramidal roof
        box(mb, 0, 0.35f, 5.2f, 8, 5, 6.5f, C);
        box(mb, 0, 0.35f, 8.48f, 2.4f, 3.8f, 0.1f, DARK);
        float w = 8.6f, y = 5.35f;
        for (int t = 0; t < 6; t++) { box(mb, 0, y, 5.2f, w, 0.75f, w * 0.78f, t % 2 == 0 ? Cd : C); y += 0.75f; w *= 0.82f; }
        cyl(mb, 0, y, 5.2f, 1.2f, 0.8f, 1.0f, 10, Cd);
        cyl(mb, 0, y + 1.0f, 5.2f, 0.4f, 0.1f, 0.9f, 8, GOLD);
        for (int s = -1; s <= 1; s += 2) {                                          // lion gate guardians
            box(mb, s * 2.2f, 0.35f, 9.2f, 1.0f, 1.2f, 1.6f, CONCRETE);
            mb.addEllipsoid(s * 2.2f, 2.0f, 9.3f, 0.45f, 0.55f, 0.6f, 6, 8, 0.62f, 0.56f, 0.46f);
        }
    }

    // VICTORIA MEMORIAL - 38 x 26
    private static void victoria(MeshBuilder mb) {
        box(mb, 0, -0.5f, 0, 38, 0.85f, 26, LAWN);
        box(mb, 0, 0.35f, 9, 18, 0.1f, 5, WATER);
        box(mb, 0, 0.35f, -2, 32, 1.3f, 15, MARBLE_D);                              // terrace
        box(mb, 0, 1.65f, -2, 26, 8.5f, 12, MARBLE);
        box(mb, 0, 1.65f, -2, 10, 10.5f, 15, MARBLE);                                // central projecting block
        archZ(mb, 0, 1.9f, 5.5f, 4.2f, 7.2f, 1f, MARBLE);
        for (int k = -3; k <= 3; k++) {
            if (Math.abs(k) <= 1) continue;
            box(mb, k * 3.4f, 3.0f, 4.05f, 1.4f, 4.5f, 0.1f, DARK);                // windows
        }
        for (int s = -1; s <= 1; s += 2) {                                           // corner pavilions
            box(mb, s * 13f, 1.65f, -2, 6, 10.5f, 13, MARBLE);
            chhatri(mb, s * 13f, 12.15f, -2, 1.6f, MARBLE, MARBLE);
            for (int q = -1; q <= 1; q += 2) cyl(mb, s * 15.4f, 12.15f, -2 + q * 5.6f, 0.5f, 0.35f, 2.4f, 8, MARBLE);
        }
        cyl(mb, 0, 12.15f, -2, 5.4f, 5.4f, 2.8f, 24, MARBLE);
        dome(mb, 0, 14.95f, -2, 5.6f, 1.15f, MARBLE, 28);
        cyl(mb, 0, 21.3f, -2, 0.9f, 0.6f, 1.6f, 10, MARBLE);
        cyl(mb, 0, 22.9f, -2, 0.18f, 0.12f, 1.6f, 6, DARK);                          // Angel of Victory
        mb.addEllipsoid(0, 24.8f, -2, 0.35f, 0.5f, 0.35f, 5, 6, 0.15f, 0.15f, 0.15f);
        box(mb, 0, 24.6f, -2, 2.0f, 0.15f, 0.25f, DARK);
        for (int s = -1; s <= 1; s += 2) {                                           // garden statues
            box(mb, s * 7f, 0.35f, 9, 1.2f, 1.6f, 1.2f, STONE);
            mb.addEllipsoid(s * 7f, 2.6f, 9, 0.45f, 0.75f, 0.45f, 6, 8, 0.22f, 0.22f, 0.22f);
        }
    }

    // STREET-FOOD STALL (thela) - ~3.4 x 2.4, front (+Z) = serving side
    private static void foodStall(MeshBuilder mb) {
        box(mb, 0, 0.55f, 0, 3.0f, 0.12f, 1.6f, WOOD);                               // cart bed
        box(mb, 0, 0.67f, 0.0f, 3.0f, 0.38f, 1.6f, new float[]{0.20f, 0.45f, 0.70f});   // painted body
        box(mb, 0, 1.05f, 0.0f, 3.1f, 0.06f, 1.7f, new float[]{0.78f, 0.78f, 0.80f});   // steel top
        for (int s = -1; s <= 1; s += 2) {
            mb.addCylinderZ(s * 1.2f, 0.32f, -0.92f, 0.32f, 0.08f, 12, 0.15f, 0.15f, 0.15f);  // wheels
            mb.addCylinderZ(s * 1.2f, 0.32f, 0.84f, 0.32f, 0.08f, 12, 0.15f, 0.15f, 0.15f);
        }
        mb.addCylinderX(-1.4f, 0.32f, 0, 0.04f, 2.8f, 6, 0.3f, 0.3f, 0.3f);        // axle
        // kadhai on a burner + steaming snacks
        cyl(mb, -0.75f, 1.11f, 0, 0.22f, 0.25f, 0.22f, 10, DARK);
        cyl(mb, -0.75f, 1.33f, 0, 0.36f, 0.52f, 0.14f, 14, new float[]{0.18f, 0.16f, 0.14f});
        for (int k = 0; k < 7; k++) {
            double a = k * 0.9;
            mb.addEllipsoid(-0.75f + (float) Math.cos(a) * 0.22f, 1.5f, (float) Math.sin(a) * 0.22f, 0.09f, 0.06f, 0.09f, 4, 6, 0.85f, 0.55f, 0.18f);
        }
        // thali stack + glass jars of sweets
        for (int k = 0; k < 4; k++) cyl(mb, 0.2f, 1.11f + k * 0.04f, 0.2f, 0.26f, 0.26f, 0.03f, 14, new float[]{0.82f, 0.82f, 0.85f});
        float[][] jar = {{1.0f, 0.65f, 0.15f}, {0.95f, 0.85f, 0.45f}, {0.85f, 0.3f, 0.2f}};
        for (int k = 0; k < 3; k++) {
            cyl(mb, 0.75f + k * 0.0f, 1.11f, -0.45f + k * 0.42f, 0.13f, 0.13f, 0.32f, 10, jar[k]);
            cyl(mb, 0.75f, 1.43f, -0.45f + k * 0.42f, 0.14f, 0.14f, 0.05f, 10, new float[]{0.9f, 0.1f, 0.1f});
        }
        // chai kettle
        cyl(mb, 1.25f, 1.11f, 0.45f, 0.14f, 0.11f, 0.26f, 10, new float[]{0.75f, 0.6f, 0.3f});
        // canopy poles + striped tarp (saffron / white / green)
        for (int i = 0; i < 4; i++) {
            float sx = (i & 1) == 0 ? -1.45f : 1.45f, sz = (i & 2) == 0 ? -0.75f : 0.75f;
            cyl(mb, sx, 1.08f, sz, 0.035f, 0.035f, 1.35f, 5, new float[]{0.6f, 0.6f, 0.62f});
        }
        float[][] stripes = {SAFFRON, WHITE, GREEN, SAFFRON, WHITE, GREEN, SAFFRON};
        for (int k = 0; k < 7; k++) {
            float x = -1.6f + (k + 0.5f) * 3.2f / 7f;
            float[] c = stripes[k];
            mb.quad(x - 0.23f, 2.43f, -1.0f, 0, 0, x + 0.23f, 2.43f, -1.0f, 1, 0,
                    x + 0.23f, 2.62f, 0.0f, 1, 1, x - 0.23f, 2.62f, 0.0f, 0, 1, 0, 0.98f, -0.19f, c[0], c[1], c[2]);
            mb.quad(x - 0.23f, 2.62f, 0.0f, 0, 0, x + 0.23f, 2.62f, 0.0f, 1, 0,
                    x + 0.23f, 2.43f, 1.0f, 1, 1, x - 0.23f, 2.43f, 1.0f, 0, 1, 0, 0.98f, 0.19f, c[0], c[1], c[2]);
            box(mb, x, 2.25f, 1.0f, 0.44f, 0.18f, 0.02f, c);                          // scalloped valance
        }
        // signboard above the front edge
        box(mb, 0, 2.66f, 0.0f, 2.2f, 0.5f, 0.08f, new float[]{1.0f, 0.82f, 0.1f});
        box(mb, 0, 2.74f, 0.05f, 1.9f, 0.32f, 0.02f, new float[]{0.75f, 0.1f, 0.08f});
        // marigold garland + bench
        for (int k = 0; k < 9; k++) mb.addEllipsoid(-1.4f + k * 0.35f, 2.18f - (float) Math.sin(k / 8.0 * Math.PI) * 0.18f, 1.02f, 0.06f, 0.06f, 0.06f, 3, 4, 1f, 0.6f, 0.05f);
        box(mb, 0, 0.42f, 1.75f, 2.0f, 0.08f, 0.38f, WOOD);
        for (int s = -1; s <= 1; s += 2) box(mb, s * 0.85f, 0, 1.75f, 0.08f, 0.42f, 0.3f, WOOD);
        // clay matka water pot
        mb.addEllipsoid(-1.85f, 0.32f, 0.6f, 0.26f, 0.3f, 0.26f, 6, 10, 0.62f, 0.32f, 0.18f);
        return;
    }

    // COCONUT PALM (unit scale ~ 9 m), curved trunk + drooping fronds
    private static void palm(MeshBuilder mb) {
        float[] T = {0.50f, 0.40f, 0.28f};
        int seg = 7;
        float px = 0, pz = 0;
        float lean = 0.10f;
        for (int i = 0; i < seg; i++) {
            float y0 = i * 1.15f, r0 = 0.24f - i * 0.016f, r1 = 0.24f - (i + 1) * 0.016f;
            float nx = (float) (lean * Math.pow((i + 1) / (float) seg, 2) * 9.0);
            mb.addLoftY(px, pz, new float[]{y0, y0 + 1.15f}, new float[]{r0, r1}, new float[]{r0, r1}, null,
                    new float[][]{{T[0] * (i % 2 == 0 ? 1f : 0.86f), T[1] * (i % 2 == 0 ? 1f : 0.86f), T[2]}}, 8, false);
            px = nx;
        }
        float ty = seg * 1.15f;
        mb.addEllipsoid(px, ty, pz, 0.34f, 0.3f, 0.34f, 5, 8, 0.38f, 0.32f, 0.16f);
        for (int k = 0; k < 4; k++) {                                               // coconuts
            double a = k * Math.PI / 2 + 0.4;
            mb.addEllipsoid(px + (float) Math.cos(a) * 0.3f, ty - 0.25f, pz + (float) Math.sin(a) * 0.3f, 0.16f, 0.18f, 0.16f, 4, 6, 0.36f, 0.42f, 0.14f);
        }
        int fronds = 9;
        for (int f = 0; f < fronds; f++) {
            double a = f * Math.PI * 2 / fronds + (f % 2) * 0.2;
            float dx = (float) Math.cos(a), dz = (float) Math.sin(a);
            float sx = -dz, sz = dx;
            float len = 3.6f + (f % 3) * 0.4f;
            int n = 6;
            for (int s = 0; s < n; s++) {
                float t0 = s / (float) n, t1 = (s + 1) / (float) n;
                float d0 = t0 * len, d1 = t1 * len;
                float y0 = ty + 0.6f * (float) Math.sin(t0 * Math.PI * 0.6) - t0 * t0 * 2.2f;
                float y1 = ty + 0.6f * (float) Math.sin(t1 * Math.PI * 0.6) - t1 * t1 * 2.2f;
                float w0 = 0.55f * (float) Math.sin(Math.max(0.15, t0) * Math.PI) + 0.05f;
                float w1 = 0.55f * (float) Math.sin(Math.max(0.15, t1) * Math.PI) + 0.05f;
                float g = 0.42f + 0.12f * (f % 3) / 2f;
                float x0 = px + dx * d0, z0 = pz + dz * d0, x1 = px + dx * d1, z1 = pz + dz * d1;
                // two-sided leaf strip with a slight V fold
                mb.quad(x0 - sx * w0, y0 - 0.08f, z0 - sz * w0, 0, 0, x1 - sx * w1, y1 - 0.08f, z1 - sz * w1, 1, 0,
                        x1, y1, z1, 1, 1, x0, y0, z0, 0, 1, 0, 1, 0, 0.16f, g, 0.12f);
                mb.quad(x0, y0, z0, 0, 0, x1, y1, z1, 1, 0,
                        x1 + sx * w1, y1 - 0.08f, z1 + sz * w1, 1, 1, x0 + sx * w0, y0 - 0.08f, z0 + sz * w0, 0, 1, 0, 1, 0, 0.18f, g + 0.04f, 0.13f);
                mb.quad(x0, y0, z0, 0, 0, x0 - sx * w0, y0 - 0.08f, z0 - sz * w0, 1, 0,
                        x1 - sx * w1, y1 - 0.08f, z1 - sz * w1, 1, 1, x1, y1, z1, 0, 1, 0, -1, 0, 0.12f, g * 0.8f, 0.10f);
                mb.quad(x0 + sx * w0, y0 - 0.08f, z0 + sz * w0, 0, 0, x0, y0, z0, 1, 0,
                        x1, y1, z1, 1, 1, x1 + sx * w1, y1 - 0.08f, z1 + sz * w1, 0, 1, 0, -1, 0, 0.12f, g * 0.8f, 0.10f);
            }
        }
    }

    // ================================================================ colliders
    /**
     * Local-frame colliders: {0, x0, z0, x1, z1, y0, y1} = wall box,  {1, x0, z0, x1, z1, yTop} = walkable slab.
     * y values are relative to the pad height.
     */
    static float[][] colliders(int id) {
        switch (id) {
            case TAJ: return new float[][]{
                    {1, -15.5f, -27.5f, 15.5f, 3.5f, 0.9f}, {1, -15f, -27f, 15f, 3f, 1.45f},
                    {0, -9f, -21f, 9f, -3f, 1.45f, 32f},
                    {0, -15f, -27f, -13f, -25f, 1.45f, 26f}, {0, 13f, -27f, 15f, -25f, 1.45f, 26f},
                    {0, -15f, 1f, -13f, 3f, 1.45f, 26f}, {0, 13f, 1f, 15f, 3f, 1.45f, 26f},
                    {0, -22.5f, -19f, -16.5f, -5f, 0f, 8f}, {0, 16.5f, -19f, 22.5f, -5f, 0f, 8f},
                    {0, -7.1f, 25.2f, -3.5f, 28.8f, 0f, 11f}, {0, 3.5f, 25.2f, 7.1f, 28.8f, 0f, 11f}};
            case INDIA_GATE: return new float[][]{{0, -8.1f, -2.2f, -3.1f, 2.2f, 0f, 22f}, {0, 3.1f, -2.2f, 8.1f, 2.2f, 0f, 22f},
                    {0, -8.1f, -2.2f, 8.1f, 2.2f, 11.4f, 22f}};
            case QUTUB: return new float[][]{{0, -2.8f, -2.8f, 2.8f, 2.8f, 0f, 34f}};
            case GATEWAY: return new float[][]{{0, -10f, -4.5f, -3.2f, 4.5f, 0f, 20f}, {0, 3.2f, -4.5f, 10f, 4.5f, 0f, 20f},
                    {0, -10f, -4.5f, 10f, 4.5f, 10.4f, 20f}};
            case CHARMINAR: return new float[][]{{0, -7f, -7f, -3.4f, -3.4f, 0f, 30f}, {0, 3.4f, -7f, 7f, -3.4f, 0f, 30f},
                    {0, -7f, 3.4f, -3.4f, 7f, 0f, 30f}, {0, 3.4f, 3.4f, 7f, 7f, 0f, 30f}, {0, -7f, -7f, 7f, 7f, 10f, 22f}};
            case GOLDEN_TEMPLE: return new float[][]{{1, -1.7f, 3f, 1.7f, 14f, 0.6f}, {1, -4.3f, -4.3f, 4.3f, 4.3f, 0.9f},
                    {0, -3.7f, -3.7f, 3.7f, 3.7f, 0.9f, 14f}, {0, -5f, -17f, 5f, -14f, 0f, 9f},
                    {0, -6f, 14f, -3f, 17f, 0f, 9f}, {0, 3f, 14f, 6f, 17f, 0f, 9f}};
            case HAWA_MAHAL: return new float[][]{{0, -13.5f, -4.5f, 13.5f, 2.6f, 0f, 9f}, {0, -9.5f, -4f, 9.5f, 1.5f, 0f, 16f},
                    {0, -4f, -3f, 4f, 0.5f, 0f, 22f}};
            case STATUE_UNITY: return new float[][]{{0, -10f, -10f, 10f, 10f, 0f, 2.35f}, {1, -10f, -10f, 10f, 10f, 2.35f}, {0, -7f, -7f, 7f, 7f, 0f, 5.35f},
                    {0, -4.5f, -4.5f, 4.5f, 4.5f, 0f, 40f}};
            case ISRO: return new float[][]{{0, -8.5f, -2f, -4.5f, 2f, 0f, 36f}, {0, -0.5f, -2.5f, 4.5f, 2.5f, 0f, 30f},
                    {0, 6f, 5.5f, 11f, 10.5f, 0f, 3.4f}};
            case GOPURAM: return new float[][]{{0, -8f, -5f, -2.4f, 5f, 0f, 26f}, {0, 2.4f, -5f, 8f, 5f, 0f, 26f},
                    {0, -8f, -5f, 8f, 5f, 4.85f, 26f}};
            case STUPA: return new float[][]{{0, -9f, -9f, 9f, 9f, 0f, 2.75f}, {1, -9f, -9f, 9f, 9f, 2.75f},
                    {0, -6.5f, -6.5f, 6.5f, 6.5f, 0f, 16f}};
            case JAGANNATH: return new float[][]{{0, -6f, -9f, 6f, 3f, 0f, 30f}, {0, -4f, 2f, -1.2f, 8.4f, 0f, 9f},
                    {0, 1.2f, 2f, 4f, 8.4f, 0f, 9f}};
            case VICTORIA: return new float[][]{{0, -16f, -9.5f, 16f, 5.5f, 0f, 1.65f}, {1, -16f, -9.5f, 16f, 5.5f, 1.65f}, {0, -16f, -8f, 16f, 4f, 1.65f, 23f},
                    {0, -5f, -9.5f, 5f, 5.5f, 1.65f, 23f}};
            default: return new float[0][];
        }
    }

    /** Bounding radius for map labels / culling. */
    static float radius(int id) {
        switch (id) {
            case TAJ: return 38f;
            case VICTORIA: return 24f;
            case GOLDEN_TEMPLE: return 24f;
            default: return 16f;
        }
    }

    /** Draw-distance (m). Tall monuments are visible from far away while flying in. */
    static float drawDist(int id) {
        switch (id) {
            case TAJ: case QUTUB: case ISRO: case STATUE_UNITY: case GOPURAM: case JAGANNATH: return 1100f;
            case FOOD_STALL: return 180f;
            case PALM: return 400f;
            default: return 800f;
        }
    }
}
