package com.godex.gxfps;

/**
 * v10 hero roster: 20 Indian heroes (Blender / MPFB humans) with ONE active skill each on a cooldown.
 * A few are free; the rest are bought in the lobby with Gold Royale gold earned in matches.
 */
public final class Heroes {
    private Heroes() {}

    // ---- skill kinds (handled in GameState.useSkill / skill timers)
    public static final int SK_HEAL = 0, SK_IRON = 1, SK_RUSH = 2, SK_SPRINT = 3, SK_FORT = 4, SK_SCAN = 5, SK_REPAIR = 6,
            SK_RAGE = 7, SK_GHOST = 8, SK_LIFESTEAL = 9, SK_RAPID = 10, SK_SMOKE = 11, SK_AIRSTRIKE = 12, SK_LEAP = 13,
            SK_LANGAR = 14, SK_HITMAN = 15, SK_SANJEEVANI = 16, SK_EMP = 17, SK_RING = 18, SK_DECOY = 19;

    /** asset id (models/hum_<id>.gxm, textures/hum_<id>.jpg) */
    public static final String[] ID = {
            "ramesh", "mahesh", "alok", "akash", "pankaj", "sunil", "sushil", "manoj", "reyansh", "sanjay",
            "mahendra", "jhonny", "vikram", "arjun", "gurpreet", "rohit", "priya", "anjali", "meera", "kavya"};

    public static final String[] NAME = {
            "RAMESH", "MAHESH", "ALOK", "AKASH", "PANKAJ", "SUNIL", "SUSHIL", "MANOJ", "REYANSH", "SANJAY",
            "MAHENDRA", "JHONNY", "VIKRAM", "ARJUN", "GURPREET", "ROHIT", "PRIYA", "ANJALI", "MEERA", "KAVYA"};

    public static final String[] TITLE = {
            "The Desi Doctor", "The Pahalwan", "The DJ", "The Toofan", "The Qila Builder", "The Desert Hawk",
            "The Mistri", "The Gussa King", "The Chhupa Rustam", "The Bahubali", "The Finisher", "The Don",
            "The Commando", "The Archer", "The Sardar", "The Hitman", "The Sanjeevani", "The Bijli", "The Chakravyuh",
            "The Maya"};

    public static final String[] SKILL = {
            "DESI ILAAJ", "PAHALWAN SKIN", "BHANGRA RUSH", "TOOFAN DASH", "QILA", "GARUD DRISHTI", "JUGAAD REPAIR",
            "GUSSA", "CHHUPA RUSTAM", "BAHUBALI", "HELICOPTER SHOT", "GAYAB", "BRAHMASTRA", "HANUMAN CHHALANG",
            "LANGAR SEVA", "HITMAN", "SANJEEVANI", "BIJLI", "CHAKRAVYUH", "MAYA DECOY"};

    public static final String[] DESC = {
            "Instantly heal 40 HP, then +4 HP/s for 4s",
            "Take 50% less damage for 6s",
            "+40% speed and +3 HP/s for 6s",
            "+65% sprint speed for 4s",
            "Raise 3 shield walls in front of you instantly",
            "Reveal enemies within 90 m on the map for 7s",
            "Fully repair helmet & vest (+1 level) and +25 HP",
            "+35% gun damage for 7s",
            "Bots lose track of you for 5s",
            "Heal 30% of the damage you deal for 8s",
            "Refill magazine, +60% fire rate for 6s",
            "Smoke cloud at your feet and +30% speed for 4s",
            "Call 3 artillery blasts where you aim (60 m)",
            "Leap 3x higher with no fall damage",
            "+6 HP/s for 6s and 20% less damage",
            "Zero spread and +50% headshot damage for 7s",
            "+12 HP/s for 5s",
            "Stun bots within 18 m for 3s",
            "Ring of 4 shield walls around you",
            "Bots within 50 m chase a decoy for 6s"};

    /** cooldown (s) and active duration (s) */
    public static final float[] CD  = {40, 45, 35, 30, 50, 40, 60, 45, 50, 45, 40, 35, 90, 25, 45, 45, 45, 50, 60, 55};
    public static final float[] DUR = { 4,  6,  6,  4,  0,  7,  0,  7,  5,  8,  6,  4,  0,  0,  6,  7,  5,  3,  0,  6};
    public static final int[] SK = {SK_HEAL, SK_IRON, SK_RUSH, SK_SPRINT, SK_FORT, SK_SCAN, SK_REPAIR, SK_RAGE, SK_GHOST,
            SK_LIFESTEAL, SK_RAPID, SK_SMOKE, SK_AIRSTRIKE, SK_LEAP, SK_LANGAR, SK_HITMAN, SK_SANJEEVANI, SK_EMP, SK_RING, SK_DECOY};

    /** price in Gold Royale gold (0 = free) */
    public static final int[] COST = {0, 600, 0, 450, 0, 700, 500, 650, 900, 800, 600, 550, 1200, 450, 750, 850, 0, 800, 900, 1000};

    /** card accent colour (r,g,b) */
    public static final int[][] COL = {
            {80, 200, 120}, {200, 120, 60}, {255, 140, 40}, {230, 60, 50}, {150, 170, 90}, {220, 180, 100}, {90, 140, 230},
            {230, 70, 60}, {120, 230, 210}, {180, 180, 190}, {80, 120, 240}, {200, 200, 210}, {255, 90, 40}, {120, 200, 80},
            {255, 170, 30}, {200, 40, 40}, {240, 110, 160}, {120, 160, 255}, {200, 60, 90}, {250, 200, 80}};

    public static final int COUNT = ID.length;

    public static boolean isFree(int h) { return COST[h] == 0; }

    /** default owned mask: all free heroes */
    public static int freeMask() {
        int m = 0;
        for (int i = 0; i < COUNT; i++) if (COST[i] == 0) m |= 1 << i;
        return m;
    }
}
