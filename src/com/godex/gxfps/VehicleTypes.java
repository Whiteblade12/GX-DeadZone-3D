package com.godex.gxfps;

/**
 * Bharat Battle Royale v7 - vehicle catalogue (15 types).
 * Wheel layouts come from tools/bake/bake_v7.py (assets/models/v7_meta.json): {x, y, z, radius}.
 * Forward = +Z, ground = 0.
 */
public final class VehicleTypes {
    private VehicleTypes() {}

    public static final int JEEP = 0, PICKUP = 1, SEDAN = 2, SPORTS = 3, TAXI = 4, TRUCK = 5, BUS = 6, TEMPO = 7,
            TANK = 8, BOAT = 9, CYCLE = 10, MOTO = 11, ARMORED = 12, POLICE = 13, AMBULANCE = 14;
    public static final int COUNT = 15;

    public static final String[] NAME = {
            "4x4 JEEP", "PICKUP", "CAR", "SPORTS CAR", "KAALI-PEELI TAXI", "TRUCK", "BUS", "TEMPO",
            "TANK", "SPEED BOAT", "CYCLE", "MOTORCYCLE", "ARMORED MONSTER", "POLICE CAR", "AMBULANCE"};

    public static final String[] MESH = {
            "veh_jeep", "veh_pickup", "veh_sedan", "veh_sports", "veh_taxi", "veh_truck", "veh_bus", "veh_tempo",
            "veh_tank", "veh_boat", "veh_cycle", "veh_moto", "veh_armored", "veh_police", "veh_ambulance"};

    /** 0 = car wheel (veh_wheel, r 0.41), 1 = spoked wheel (veh_cwheel, r 1), -1 = none (tracks / hull). */
    public static final int[] WHEEL_MESH = {0, 0, 0, 0, 0, 0, 0, 0, -1, -1, 1, 1, 0, 0, 0};
    /** wheel width multiplier */
    public static final float[] WHEEL_W = {1f, 1.05f, 0.9f, 0.95f, 0.9f, 1.2f, 1.35f, 0.75f, 1f, 1f, 1f, 3.2f, 1.25f, 0.95f, 1.05f};

    public static final float[][][] WHEELS = {
            {{-0.82f, 0.41f, 1.10f, 0.41f}, {0.82f, 0.41f, 1.10f, 0.41f}, {-0.82f, 0.41f, -1.05f, 0.41f}, {0.82f, 0.41f, -1.05f, 0.41f}},
            {{-0.86f, 0.41f, 1.25f, 0.41f}, {0.86f, 0.41f, 1.25f, 0.41f}, {-0.86f, 0.41f, -1.20f, 0.41f}, {0.86f, 0.41f, -1.20f, 0.41f}},
            {{-0.553f, 0.358f, 1.195f, 0.358f}, {0.553f, 0.358f, 1.195f, 0.358f}, {-0.553f, 0.358f, -1.108f, 0.358f}, {0.553f, 0.358f, -1.108f, 0.358f}},
            {{-0.638f, 0.368f, 1.245f, 0.368f}, {0.638f, 0.368f, 1.245f, 0.368f}, {-0.638f, 0.368f, -1.171f, 0.368f}, {0.638f, 0.368f, -1.171f, 0.368f}},
            {{-0.585f, 0.36f, 1.227f, 0.36f}, {0.585f, 0.36f, 1.227f, 0.36f}, {-0.585f, 0.36f, -1.149f, 0.36f}, {0.585f, 0.36f, -1.149f, 0.36f}},
            {{-0.75f, 0.564f, 2.293f, 0.564f}, {0.75f, 0.564f, 2.293f, 0.564f}, {-0.75f, 0.564f, -1.296f, 0.564f}, {0.75f, 0.564f, -1.296f, 0.564f}},
            {{-1.121f, 0.314f, 3.835f, 0.314f}, {1.122f, 0.314f, 3.835f, 0.314f}, {-1.045f, 0.314f, -3.832f, 0.314f}, {1.05f, 0.314f, -3.832f, 0.314f}},
            {{0f, 0.32f, 1.05f, 0.32f}, {-0.62f, 0.32f, -0.95f, 0.32f}, {0.62f, 0.32f, -0.95f, 0.32f}},
            {},
            {},
            {{0f, 0.302f, 0.623f, 0.302f}, {0f, 0.302f, -0.623f, 0.302f}},
            {{0f, 0.33f, 0.74f, 0.33f}, {0f, 0.33f, -0.70f, 0.33f}},
            {{-0.869f, 0.439f, 1.70f, 0.439f}, {0.869f, 0.439f, 1.70f, 0.439f}, {-0.869f, 0.439f, -1.354f, 0.439f}, {0.869f, 0.439f, -1.354f, 0.439f}},
            {{-0.60f, 0.404f, 1.228f, 0.404f}, {0.60f, 0.404f, 1.228f, 0.404f}, {-0.60f, 0.404f, -1.228f, 0.404f}, {0.60f, 0.404f, -1.228f, 0.404f}},
            {{-0.66f, 0.433f, 1.72f, 0.433f}, {0.66f, 0.433f, 1.72f, 0.433f}, {-0.66f, 0.433f, -1.47f, 0.433f}, {0.66f, 0.433f, -1.47f, 0.433f}},
    };

    /** collision half extents (x, z) and roof height */
    public static final float[] HALF_W = {1.10f, 1.12f, 0.98f, 0.98f, 0.98f, 1.25f, 1.30f, 0.71f, 1.90f, 1.15f, 0.30f, 0.40f, 1.22f, 1.00f, 1.10f};
    public static final float[] HALF_L = {1.83f, 2.05f, 2.22f, 2.12f, 2.15f, 3.60f, 5.50f, 1.75f, 4.30f, 2.80f, 0.92f, 1.04f, 2.70f, 2.35f, 2.70f};
    public static final float[] HEIGHT = {1.88f, 1.80f, 1.55f, 1.35f, 1.80f, 3.10f, 3.20f, 1.78f, 2.60f, 1.90f, 1.00f, 1.16f, 2.00f, 1.75f, 2.60f};

    /** top speed m/s, reverse m/s, acceleration response, turn rate */
    public static final float[] MAX_FWD = {13.2f, 14.5f, 15.5f, 20.0f, 15.0f, 11.5f, 11.0f, 10.0f, 8.5f, 17.0f, 8.0f, 19.5f, 13.0f, 16.5f, 15.0f};
    public static final float[] MAX_REV = {6.5f, 6.5f, 6.5f, 7f, 6.5f, 5f, 4.5f, 4.5f, 4.5f, 5f, 2.5f, 3.5f, 6f, 6.5f, 6f};
    public static final float[] ACCEL = {3.8f, 3.8f, 3.6f, 4.6f, 3.6f, 2.2f, 1.8f, 2.6f, 1.6f, 2.6f, 3.0f, 4.4f, 3.0f, 4.0f, 3.4f};
    public static final float[] TURN = {1.85f, 1.80f, 1.95f, 2.15f, 1.95f, 1.20f, 0.95f, 2.10f, 1.05f, 1.35f, 2.60f, 2.40f, 1.55f, 2.0f, 1.7f};
    public static final float[] HP = {400f, 420f, 360f, 320f, 360f, 650f, 800f, 300f, 2600f, 380f, 120f, 220f, 1100f, 420f, 500f};
    /** coin price at a shop terminal (0 = not sold) */
    public static final int[] PRICE = {450, 450, 400, 650, 380, 600, 700, 300, 2500, 0, 120, 380, 1200, 0, 0};

    /** chase camera distance & height */
    public static final float[] CAM_BACK = {5.6f, 6.0f, 6.0f, 5.8f, 6.0f, 9.0f, 12.5f, 5.2f, 10.5f, 7.5f, 3.6f, 4.2f, 7.0f, 6.2f, 7.2f};
    public static final float[] CAM_UP = {2.3f, 2.3f, 2.2f, 2.0f, 2.3f, 3.6f, 4.2f, 2.3f, 4.0f, 2.8f, 1.7f, 1.9f, 2.8f, 2.3f, 3.0f};

    /** v10 driver seat (Blender gen_vehicles.py veh_seats.json): local x, cushion y, cushion z; pose 0 car, 1 bike, 2 cycle, 3 tank hatch */
    public static final float[] SEAT_X = {-0.40f, -0.411f, -0.36f, -0.36f, -0.36f, -0.45f, -0.6f, 0f, 0.4f, -0.25f, 0f, 0f, -0.448f, -0.367f, -0.404f};
    public static final float[] SEAT_Y = {0.86f, 0.675f, 0.547f, 0.552f, 0.548f, 1.62f, 1.25f, 0.92f, 1.95f, 1.11f, 1.0f, 0.96f, 0.691f, 0.672f, 0.688f};
    public static final float[] SEAT_Z = {-0.40f, 0.769f, 0.476f, -0.052f, 0.433f, 1.95f, 4.4f, 0.70f, -0.6f, -0.5f, -0.2f, -0.30f, 0.99f, 0.745f, 1.26f};
    public static final int[] SEAT_POSE = {0, 0, 0, 0, 0, 0, 0, 1, 3, 0, 2, 1, 0, 0, 0};

    public static boolean isWater(int t) { return t == BOAT; }
    public static boolean isTwoWheel(int t) { return t == CYCLE || t == MOTO; }
    public static boolean hasCannon(int t) { return t == TANK; }
    public static boolean canSiren(int t) { return t == POLICE || t == AMBULANCE; }

    public static int clampType(int t) { return t < 0 || t >= COUNT ? 0 : t; }
}
