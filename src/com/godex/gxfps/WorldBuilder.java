package com.godex.gxfps;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds rich 3D architectural world geometry from a 24x24 Level grid:
 * - Multi-height outer bastion walls (4.5m) + watchtower corner pylons (6.2m)
 * - 3.2m interior buildings with 3D roofs, base plinths, top parapets & corner pillars
 * - Framed 2.45m 3D doorways with lintel beams between courtyards and indoor rooms
 * - Indoor ceilings with steel rafters and 3D emissive light fixtures
 * - Per-tile floor mesh with baked corner/wall Ambient Occlusion (AO)
 *
 * Textured world vertex layout (STRIDE = 9 floats = 36 bytes):
 *   x, y, z,  u, v,  nx, ny, nz,  ao
 */
public class WorldBuilder {

    public static final int FLOATS_PER_VERT = 9;
    public static final int STRIDE_BYTES = FLOATS_PER_VERT * 4;

    public static final float ROOM_H = 3.20f;
    public static final float DOOR_H = 2.42f;
    public static final float OUTER_H = 4.50f;

    public static class SceneLight {
        public final float x, y, z;
        public final float r, g, b;
        public final float radius;

        public SceneLight(float x, float y, float z, float r, float g, float b, float radius) {
            this.x = x; this.y = y; this.z = z;
            this.r = r; this.g = g; this.b = b;
            this.radius = radius;
        }
    }

    public static class BuiltWorld {
        // 1..8 = wall materials, 9 = floor, 10 = ceiling, 11 = architectural trim/pillars/beams
        public final FloatBuffer[] texBufs = new FloatBuffer[12];
        public final int[] texCounts = new int[12];
        // Emissive lamp cores (interleaved MeshBuilder.Mesh: pos+norm+col)
        public MeshBuilder.Mesh lampCores;
        public final List<SceneLight> lights = new ArrayList<SceneLight>();
    }

    private static FloatBuffer pack(List<Float> list) {
        int n = list.size();
        float[] arr = new float[n];
        for (int i = 0; i < n; i++) arr[i] = list.get(i);
        ByteBuffer bb = ByteBuffer.allocateDirect(n * 4);
        bb.order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        fb.put(arr);
        fb.position(0);
        return fb;
    }

    private static void putV(List<Float> dst, float x, float y, float z,
                             float u, float v, float nx, float ny, float nz, float ao) {
        dst.add(x); dst.add(y); dst.add(z);
        dst.add(u); dst.add(v);
        dst.add(nx); dst.add(ny); dst.add(nz);
        dst.add(ao);
    }

    private static void addQuadAO(List<Float> dst,
                                  float x0, float y0, float z0, float u0, float v0, float ao0,
                                  float x1, float y1, float z1, float u1, float v1, float ao1,
                                  float x2, float y2, float z2, float u2, float v2, float ao2,
                                  float x3, float y3, float z3, float u3, float v3, float ao3,
                                  float nx, float ny, float nz) {
        putV(dst, x0, y0, z0, u0, v0, nx, ny, nz, ao0);
        putV(dst, x1, y1, z1, u1, v1, nx, ny, nz, ao1);
        putV(dst, x2, y2, z2, u2, v2, nx, ny, nz, ao2);
        putV(dst, x0, y0, z0, u0, v0, nx, ny, nz, ao0);
        putV(dst, x2, y2, z2, u2, v2, nx, ny, nz, ao2);
        putV(dst, x3, y3, z3, u3, v3, nx, ny, nz, ao3);
    }

    private static void addBoxTex(List<Float> dst, float x0, float y0, float z0,
                                  float x1, float y1, float z1, float uvScale, float aoBot, float aoTop) {
        float uX = (x1 - x0) * uvScale;
        float uZ = (z1 - z0) * uvScale;
        float vY = (y1 - y0) * uvScale;
        // +Z
        addQuadAO(dst, x0, y0, z1, 0, 0, aoBot, x1, y0, z1, uX, 0, aoBot,
                  x1, y1, z1, uX, vY, aoTop, x0, y1, z1, 0, vY, aoTop, 0, 0, 1);
        // -Z
        addQuadAO(dst, x1, y0, z0, 0, 0, aoBot, x0, y0, z0, uX, 0, aoBot,
                  x0, y1, z0, uX, vY, aoTop, x1, y1, z0, 0, vY, aoTop, 0, 0, -1);
        // +X
        addQuadAO(dst, x1, y0, z1, 0, 0, aoBot, x1, y0, z0, uZ, 0, aoBot,
                  x1, y1, z0, uZ, vY, aoTop, x1, y1, z1, 0, vY, aoTop, 1, 0, 0);
        // -X
        addQuadAO(dst, x0, y0, z0, 0, 0, aoBot, x0, y0, z1, uZ, 0, aoBot,
                  x0, y1, z1, uZ, vY, aoTop, x0, y1, z0, 0, vY, aoTop, -1, 0, 0);
        // +Y
        addQuadAO(dst, x0, y1, z1, 0, 0, aoTop, x1, y1, z1, uX, 0, aoTop,
                  x1, y1, z0, uX, uZ, aoTop, x0, y1, z0, 0, uZ, aoTop, 0, 1, 0);
        // -Y
        addQuadAO(dst, x0, y0, z0, 0, 0, aoBot, x1, y0, z0, uX, 0, aoBot,
                  x1, y0, z1, uX, uZ, aoBot, x0, y0, z1, 0, uZ, aoBot, 0, -1, 0);
    }

    private static boolean solid(int[][] map, int x, int y) {
        if (x < 0 || y < 0 || x >= Level.N || y >= Level.N) return true;
        return map[y][x] > 0;
    }

    /** Vertex AO at grid intersection (gx, gz) on the floor (0..N). */
    private static float floorCornerAO(int[][] map, int gx, int gz) {
        int walls = 0;
        if (solid(map, gx - 1, gz - 1)) walls++;
        if (solid(map, gx, gz - 1)) walls++;
        if (solid(map, gx - 1, gz)) walls++;
        if (solid(map, gx, gz)) walls++;
        if (walls >= 3) return 0.38f;
        if (walls == 2) return 0.54f;
        if (walls == 1) return 0.74f;
        return 1.0f;
    }

    /** Classify indoor roofed floor tiles vs open-sky courtyards. */
    private static boolean[][] computeIndoor(int[][] map) {
        int N = Level.N;
        boolean[][] in = new boolean[N][N];
        for (int y = 2; y < N - 2; y++) {
            for (int x = 2; x < N - 2; x++) {
                if (map[y][x] != 0) continue;
                int wN = 99, wS = 99, wW = 99, wE = 99;
                for (int d = 1; d <= 3; d++) {
                    if (wN == 99 && solid(map, x, y - d) && y - d > 0) wN = d;
                    if (wS == 99 && solid(map, x, y + d) && y + d < N - 1) wS = d;
                    if (wW == 99 && solid(map, x - d, y) && x - d > 0) wW = d;
                    if (wE == 99 && solid(map, x + d, y) && x + d < N - 1) wE = d;
                }
                boolean nsTight = (wN + wS <= 4);
                boolean ewTight = (wW + wE <= 4);
                // Enclosed room interior or doorway between two room wall segments
                if ((nsTight && ewTight) || (wN == 1 && wS == 1) || (wW == 1 && wE == 1)) {
                    in[y][x] = true;
                }
            }
        }
        return in;
    }

    private static boolean isDoorway(int[][] map, int x, int y) {
        if (x <= 1 || y <= 1 || x >= Level.N - 2 || y >= Level.N - 2) return false;
        if (map[y][x] != 0) return false;
        boolean lrWalls = map[y][x - 1] > 0 && map[y][x + 1] > 0 && map[y - 1][x] == 0 && map[y + 1][x] == 0;
        boolean udWalls = map[y - 1][x] > 0 && map[y + 1][x] > 0 && map[y][x - 1] == 0 && map[y][x + 1] == 0;
        return lrWalls || udWalls;
    }

    public static BuiltWorld build(int[][] map, int mapIndex) {
        int N = Level.N;
        BuiltWorld out = new BuiltWorld();
        List<List<Float>> lists = new ArrayList<List<Float>>(12);
        for (int i = 0; i < 12; i++) lists.add(new ArrayList<Float>(i == 0 ? 4 : 2048));

        boolean[][] indoor = computeIndoor(map);
        MeshBuilder lampMb = new MeshBuilder();

        // 1. Per-tile floor + indoor ceilings + 3D doorways
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                int cell = map[y][x];
                if (cell == 0) {
                    float ao00 = floorCornerAO(map, x, y);
                    float ao10 = floorCornerAO(map, x + 1, y);
                    float ao11 = floorCornerAO(map, x + 1, y + 1);
                    float ao01 = floorCornerAO(map, x, y + 1);
                    if (indoor[y][x]) {
                        ao00 *= 0.92f; ao10 *= 0.92f; ao11 *= 0.92f; ao01 *= 0.92f;
                    }
                    // Floor quad (normal +Y)
                    addQuadAO(lists.get(9),
                            x, 0f, y + 1, x, y + 1, ao01,
                            x + 1, 0f, y + 1, x + 1, y + 1, ao11,
                            x + 1, 0f, y, x + 1, y, ao10,
                            x, 0f, y, x, y, ao00,
                            0, 1, 0);

                    boolean door = isDoorway(map, x, y);
                    if (indoor[y][x] || door) {
                        // Ceiling slab underside + top roof surface so building looks solid from outside
                        addQuadAO(lists.get(10),
                                x, ROOM_H, y, x, y, 0.72f,
                                x + 1, ROOM_H, y, x + 1, y, 0.72f,
                                x + 1, ROOM_H, y + 1, x + 1, y + 1, 0.72f,
                                x, ROOM_H, y + 1, x, y + 1, 0.72f,
                                0, -1, 0);
                        addQuadAO(lists.get(11),
                                x, ROOM_H + 0.16f, y + 1, x, y + 1, 0.95f,
                                x + 1, ROOM_H + 0.16f, y + 1, x + 1, y + 1, 0.95f,
                                x + 1, ROOM_H + 0.16f, y, x + 1, y, 0.95f,
                                x, ROOM_H + 0.16f, y, x, y, 0.95f,
                                0, 1, 0);
                        // Steel ceiling cross-beam every 2nd tile
                        if ((x + y) % 2 == 0 && !door) {
                            addBoxTex(lists.get(11), x, ROOM_H - 0.12f, y + 0.42f,
                                      x + 1f, ROOM_H, y + 0.58f, 1.0f, 0.65f, 0.80f);
                        }
                    }

                    // 3D Doorway Lintel Header + Side Doorjamb Trim!
                    if (door) {
                        int wallMat = map[y][x - 1] > 0 ? map[y][x - 1]
                                : (map[y - 1][x] > 0 ? map[y - 1][x] : 2);
                        addBoxTex(lists.get(wallMat), x, DOOR_H, y, x + 1f, ROOM_H + 0.16f, y + 1f,
                                  1.0f, 0.68f, 0.90f);
                        addBoxTex(lists.get(11), x - 0.02f, DOOR_H - 0.08f, y - 0.02f,
                                  x + 1.02f, DOOR_H + 0.02f, y + 1.02f, 1.0f, 0.75f, 0.85f);
                    }
                    continue;
                }

                // Solid Wall Cell (1..8)
                boolean outer = (x == 0 || y == 0 || x == N - 1 || y == N - 1);
                float wh = outer ? OUTER_H : ROOM_H;
                float vTop = wh / ROOM_H;

                // Roof cap on interior walls + parapet trim
                if (!outer) {
                    addQuadAO(lists.get(11),
                            x, wh + 0.18f, y + 1, 0, 1, 0.96f,
                            x + 1, wh + 0.18f, y + 1, 1, 1, 0.96f,
                            x + 1, wh + 0.18f, y, 1, 0, 0.96f,
                            x, wh + 0.18f, y, 0, 0, 0.96f,
                            0, 1, 0);
                }

                // North face (-Z, facing y-1)
                if (y > 0 && map[y - 1][x] == 0) {
                    float aoL = solid(map, x - 1, y - 1) ? 0.42f : 0.62f;
                    float aoR = solid(map, x + 1, y - 1) ? 0.42f : 0.62f;
                    float aoT = indoor[y - 1][x] ? 0.68f : 0.98f;
                    addQuadAO(lists.get(cell),
                            x + 1, 0f, y, 0f, 0f, aoR,
                            x, 0f, y, 1f, 0f, aoL,
                            x, wh, y, 1f, vTop, aoT,
                            x + 1, wh, y, 0f, vTop, aoT,
                            0, 0, -1);
                    // 3D Concrete Base Plinth + Top Cornice Ledge
                    addBoxTex(lists.get(11), x, 0f, y - 0.06f, x + 1f, 0.18f, y, 1f, 0.55f, 0.78f);
                    addBoxTex(lists.get(11), x - 0.03f, wh, y - 0.07f, x + 1.03f, wh + 0.18f, y + 0.04f, 1f, 0.80f, 0.96f);
                }
                // South face (+Z, facing y+1)
                if (y < N - 1 && map[y + 1][x] == 0) {
                    float aoL = solid(map, x - 1, y + 1) ? 0.42f : 0.62f;
                    float aoR = solid(map, x + 1, y + 1) ? 0.42f : 0.62f;
                    float aoT = indoor[y + 1][x] ? 0.68f : 0.98f;
                    addQuadAO(lists.get(cell),
                            x, 0f, y + 1, 0f, 0f, aoL,
                            x + 1, 0f, y + 1, 1f, 0f, aoR,
                            x + 1, wh, y + 1, 1f, vTop, aoT,
                            x, wh, y + 1, 0f, vTop, aoT,
                            0, 0, 1);
                    addBoxTex(lists.get(11), x, 0f, y + 1f, x + 1f, 0.18f, y + 1.06f, 1f, 0.55f, 0.78f);
                    addBoxTex(lists.get(11), x - 0.03f, wh, y + 0.96f, x + 1.03f, wh + 0.18f, y + 1.07f, 1f, 0.80f, 0.96f);
                }
                // West face (-X, facing x-1)
                if (x > 0 && map[y][x - 1] == 0) {
                    float aoN = solid(map, x - 1, y - 1) ? 0.42f : 0.62f;
                    float aoS = solid(map, x - 1, y + 1) ? 0.42f : 0.62f;
                    float aoT = indoor[y][x - 1] ? 0.68f : 0.98f;
                    addQuadAO(lists.get(cell),
                            x, 0f, y, 0f, 0f, aoN,
                            x, 0f, y + 1, 1f, 0f, aoS,
                            x, wh, y + 1, 1f, vTop, aoT,
                            x, wh, y, 0f, vTop, aoT,
                            -1, 0, 0);
                    addBoxTex(lists.get(11), x - 0.06f, 0f, y, x, 0.18f, y + 1f, 1f, 0.55f, 0.78f);
                    addBoxTex(lists.get(11), x - 0.07f, wh, y - 0.03f, x + 0.04f, wh + 0.18f, y + 1.03f, 1f, 0.80f, 0.96f);
                }
                // East face (+X, facing x+1)
                if (x < N - 1 && map[y][x + 1] == 0) {
                    float aoN = solid(map, x + 1, y - 1) ? 0.42f : 0.62f;
                    float aoS = solid(map, x + 1, y + 1) ? 0.42f : 0.62f;
                    float aoT = indoor[y][x + 1] ? 0.68f : 0.98f;
                    addQuadAO(lists.get(cell),
                            x + 1, 0f, y + 1, 0f, 0f, aoS,
                            x + 1, 0f, y, 1f, 0f, aoN,
                            x + 1, wh, y, 1f, vTop, aoT,
                            x + 1, wh, y + 1, 0f, vTop, aoT,
                            1, 0, 0);
                    addBoxTex(lists.get(11), x + 1f, 0f, y, x + 1.06f, 0.18f, y + 1f, 1f, 0.55f, 0.78f);
                    addBoxTex(lists.get(11), x + 0.96f, wh, y - 0.03f, x + 1.07f, wh + 0.18f, y + 1.03f, 1f, 0.80f, 0.96f);
                }
            }
        }

        // 2. Perimeter Watchtowers / Bastion Pylons around the compound skyline
        int[][] towers = {{0, 0}, {12, 0}, {23, 0}, {0, 12}, {23, 12}, {0, 23}, {12, 23}, {23, 23}};
        for (int i = 0; i < towers.length; i++) {
            float tx = towers[i][0], tz = towers[i][1];
            addBoxTex(lists.get(11), tx - 0.2f, OUTER_H, tz - 0.2f, tx + 1.2f, 6.6f, tz + 1.2f, 0.5f, 0.75f, 1.0f);
            addBoxTex(lists.get(3), tx - 0.35f, 6.6f, tz - 0.35f, tx + 1.35f, 7.2f, tz + 1.35f, 0.5f, 0.85f, 1.0f);
            // Floodlight beacon atop tower
            lampMb.addBox(tx + 0.5f, 6.45f, tz + 0.5f, 0.55f, 0.28f, 0.55f, 1.0f, 0.95f, 0.82f, 1.0f);
        }

        // 3. Place 3D Scene Lights + Emissive Ceiling/Wall Lamp Fixtures across the compound
        for (int gy = 2; gy <= 21; gy += 5) {
            for (int gx = 2; gx <= 21; gx += 5) {
                int lx = -1, ly = -1;
                for (int r = 0; r <= 2 && lx == -1; r++) {
                    for (int dy = -r; dy <= r && lx == -1; dy++) {
                        for (int dx = -r; dx <= r && lx == -1; dx++) {
                            int nx = gx + dx, ny = gy + dy;
                            if (nx >= 1 && ny >= 1 && nx < N - 1 && ny < N - 1 && map[ny][nx] == 0) {
                                lx = nx; ly = ny;
                            }
                        }
                    }
                }
                if (lx == -1) continue;
                float wx = lx + 0.5f, wz = ly + 0.5f;
                // Choose light color from nearby wall theme or map theme
                int nearMat = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int m = map[ly + dy][lx + dx];
                        if (m == 8 || m == 4 || m == 7) nearMat = m;
                    }
                }
                float lr, lg, lb;
                if (nearMat == 8) { // Hazard amber/red industrial glow
                    lr = 1.0f; lg = 0.52f; lb = 0.16f;
                } else if (nearMat == 4 || mapIndex == 1) { // High-tech cool cyan/white LED
                    lr = 0.48f; lg = 0.88f; lb = 1.0f;
                } else if (nearMat == 7) { // Clean medical white-teal
                    lr = 0.85f; lg = 0.98f; lb = 1.0f;
                } else if (mapIndex == 2) { // Foundry warm sodium lamp
                    lr = 1.0f; lg = 0.68f; lb = 0.34f;
                } else { // Warm tactical compound tungsten floodlight
                    lr = 1.0f; lg = 0.86f; lb = 0.66f;
                }

                float wy = indoor[ly][lx] ? (ROOM_H - 0.08f) : 2.85f;
                out.lights.add(new SceneLight(wx, wy - 0.25f, wz, lr, lg, lb, 8.8f));
                if (indoor[ly][lx]) {
                    // Ceiling light housing + bright emissive panel
                    addBoxTex(lists.get(11), wx - 0.34f, ROOM_H - 0.07f, wz - 0.16f,
                              wx + 0.34f, ROOM_H, wz + 0.16f, 1f, 0.85f, 0.95f);
                    lampMb.addBox(wx, ROOM_H - 0.075f, wz, 0.58f, 0.03f, 0.24f, lr, lg, lb, 1.0f);
                } else {
                    // Tall outdoor tactical street/floodlight post if near a wall, or overhead cable lamp
                    lampMb.addBox(wx, wy, wz, 0.34f, 0.08f, 0.34f, lr, lg, lb, 1.0f);
                }
            }
        }

        for (int i = 1; i < 12; i++) {
            out.texBufs[i] = pack(lists.get(i));
            out.texCounts[i] = lists.get(i).size() / FLOATS_PER_VERT;
        }
        out.lampCores = lampMb.finish();
        return out;
    }
}
