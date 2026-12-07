package com.godex.gxfps;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * v11 GX STORE (replaces the v7 Gold Royale lucky-draw screen as the lobby shop).
 *
 * One currency: GEMS (the persistent wallet is still the {@code gs.gold} int - only the name changed, so old saves
 * keep their balance). Tabs: FEATURED (daily deals + GX Royale draw), OUTFITS, WEAPON SKINS, PETS, PARACHUTES,
 * HEROES, BUNDLES, GEMS. Every item has a rarity (COMMON..MYTHIC) and a gem price; ownership + equipped loadout are
 * persisted in SharedPreferences. Heroes and parachutes keep their legacy bitmasks (so nothing a player owned is lost).
 */
public final class Store {
    public static final int CAT_FEATURED = 0, CAT_OUTFIT = 1, CAT_WSKIN = 2, CAT_PET = 3, CAT_CHUTE = 4, CAT_HERO = 5,
            CAT_BUNDLE = 6, CAT_GEMS = 7;
    public static final String[] TABS = {"FEATURED", "OUTFITS", "WEAPON SKINS", "PETS", "PARACHUTES", "HEROES", "BUNDLES", "GEMS"};

    public static final int COMMON = 0, RARE = 1, EPIC = 2, LEGENDARY = 3, MYTHIC = 4;
    public static final String[] RARITY = {"COMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC"};
    public static final int[][] RARITY_RGB = {{150, 160, 172}, {60, 150, 255}, {176, 82, 255}, {255, 170, 30}, {255, 60, 90}};
    public static final int[] RARITY_PRICE = {150, 400, 900, 1800, 3200};

    // ---------------------------------------------------------------- weapon skins (finish applied in the gun shader)
    /** name, rarity, tint r g b, unlit/glow, spec, rim, anim (0 none, 1 tiranga, 2 neon pulse, 3 inferno, 4 diamond sparkle) */
    public static final String[] WSKIN_NAME = {"FACTORY", "MIDNIGHT MATTE", "DESERT TAN", "JUNGLE CAMO", "ARCTIC WHITE",
            "CRIMSON CARBON", "ROYAL GOLD", "CHROME MIRROR", "TIRANGA", "NEON CYBER", "RAKSHAS INFERNO", "GX DIAMOND"};
    public static final int[] WSKIN_RARITY = {COMMON, COMMON, COMMON, RARE, RARE, RARE, EPIC, EPIC, LEGENDARY, LEGENDARY, MYTHIC, MYTHIC};
    public static final float[][] WSKIN = {
            {1.05f, 1.05f, 1.05f, 0f, 0.9f, 0.25f, 0},
            {0.42f, 0.43f, 0.48f, 0f, 0.35f, 0.20f, 0},
            {1.25f, 1.02f, 0.72f, 0f, 0.45f, 0.25f, 0},
            {0.62f, 0.86f, 0.48f, 0f, 0.40f, 0.20f, 0},
            {1.70f, 1.72f, 1.78f, 0.05f, 0.8f, 0.35f, 0},
            {1.25f, 0.30f, 0.26f, 0f, 1.5f, 0.45f, 0},
            {1.75f, 1.30f, 0.45f, 0.06f, 2.2f, 0.85f, 0},
            {1.55f, 1.60f, 1.72f, 0.04f, 2.6f, 0.95f, 0},
            {1f, 1f, 1f, 0.12f, 1.2f, 0.6f, 1},
            {0.35f, 1.30f, 1.55f, 0.30f, 1.6f, 0.9f, 2},
            {1.70f, 0.45f, 0.12f, 0.30f, 1.4f, 0.9f, 3},
            {1.10f, 1.60f, 1.85f, 0.25f, 2.6f, 1.0f, 4},
    };
    public static final String[] WEAPON_SHORT = {"G18", "M1887", "MP40", "SCAR", "AWM"};   // = GameState weapon index

    /** gun finish for weapon w at time t: {r,g,b,unlit,spec,rim} (animated finishes for LEGENDARY+) */
    public float[] gunFinish(int w, float t) { return finish(equippedSkin(w), t); }

    /** finish of skin s at time t: {r,g,b,unlit,spec,rim} */
    public static float[] finish(int s, float t) {
        if (s < 0 || s >= WSKIN.length) s = 0;
        float[] k = WSKIN[s];
        float r = k[0], g = k[1], b = k[2], un = k[3];
        switch ((int) k[6]) {
            case 1: {  // tiranga: saffron -> white -> green sweep
                float ph = (t * 0.35f) % 3f;
                float[][] c = {{1.75f, 0.85f, 0.25f}, {1.8f, 1.8f, 1.8f}, {0.25f, 1.25f, 0.45f}};
                int i0 = (int) ph, i1 = (i0 + 1) % 3; float f = ph - i0;
                r = c[i0][0] * (1 - f) + c[i1][0] * f; g = c[i0][1] * (1 - f) + c[i1][1] * f; b = c[i0][2] * (1 - f) + c[i1][2] * f;
                break;
            }
            case 2: un = 0.18f + 0.22f * (0.5f + 0.5f * (float) Math.sin(t * 4.2f)); break;
            case 3: { float fl = 0.5f + 0.5f * (float) Math.sin(t * 7.3f) * (float) Math.sin(t * 2.9f + 1f); un = 0.2f + 0.3f * fl; g = 0.35f + 0.35f * fl; break; }
            case 4: un = 0.15f + 0.25f * (float) Math.pow(0.5f + 0.5f * Math.sin(t * 5.5f), 6.0); break;
        }
        return new float[]{r, g, b, un, k[4], k[5]};
    }

    // ---------------------------------------------------------------- catalog
    public static final class Item {
        public final String id; public final int cat; public final String name; public final int rarity; public final int price;
        public final int a, b; public final String desc; public String[] bundle;
        Item(String id, int cat, String name, int rarity, int price, int a, int b, String desc) {
            this.id = id; this.cat = cat; this.name = name; this.rarity = rarity; this.price = price; this.a = a; this.b = b; this.desc = desc;
        }
    }

    public final List<Item> items = new ArrayList<Item>();
    private final Set<String> owned = new HashSet<String>();
    private final GameState gs;
    private final SharedPreferences sp;
    public final int[] wskinEquipped = new int[5];

    public Store(GameState gs, SharedPreferences sp) {
        this.gs = gs; this.sp = sp;
        Set<String> s = sp.getStringSet("store_owned", null);
        if (s != null) owned.addAll(s);
        for (int w = 0; w < 5; w++) wskinEquipped[w] = Math.max(0, Math.min(WSKIN.length - 1, sp.getInt("wskin_" + w, 0)));
        build();
    }

    private void build() {
        // weapon skins: 11 finishes x 5 guns
        for (int w = 0; w < 5; w++)
            for (int s = 1; s < WSKIN.length; s++) {
                int r = WSKIN_RARITY[s];
                items.add(new Item("ws_" + w + "_" + s, CAT_WSKIN, WSKIN_NAME[s] + " " + WEAPON_SHORT[w], r, RARITY_PRICE[r] + w * 20, w, s,
                        r >= LEGENDARY ? "Animated finish \u2022 glows in the dark" : (r == EPIC ? "Polished metallic finish" : "Durable field finish")));
            }
        // parachutes (legacy bitmask)
        int[] chuteR = {COMMON, EPIC, LEGENDARY, LEGENDARY, MYTHIC};
        for (int k = 1; k < IslandRenderer.CHUTE_SKINS; k++)
            items.add(new Item("chute_" + k, CAT_CHUTE, IslandRenderer.CHUTE_NAMES[k] + " CANOPY", chuteR[k], RARITY_PRICE[chuteR[k]], k, 0, "Blender ram-air canopy \u2022 seen by every player in the drop"));
        // heroes (legacy bitmask + Heroes.COST in gems)
        for (int h = 0; h < Heroes.COUNT; h++) {
            if (Heroes.COST[h] <= 0) continue;
            int r = Heroes.COST[h] >= 1000 ? LEGENDARY : Heroes.COST[h] >= 800 ? EPIC : RARE;
            items.add(new Item("hero_" + h, CAT_HERO, Heroes.NAME[h], r, Heroes.COST[h], h, 0, "Skill: " + Heroes.SKILL[h]));
        }
        // bundles (~25 % cheaper than the parts)
        addBundle("b_tiranga", "TIRANGA BUNDLE", LEGENDARY, "Tiranga canopy + Tiranga finish on all 5 guns",
                "chute_2", "ws_0_8", "ws_1_8", "ws_2_8", "ws_3_8", "ws_4_8");
        addBundle("b_inferno", "RAKSHAS INFERNO BUNDLE", MYTHIC, "Inferno canopy + Inferno finish on all 5 guns",
                "chute_4", "ws_0_10", "ws_1_10", "ws_2_10", "ws_3_10", "ws_4_10");
        addBundle("b_royal", "ROYAL GOLD BUNDLE", EPIC, "Royal Gold canopy + Royal Gold SCAR, AWM & G18",
                "chute_1", "ws_3_6", "ws_4_6", "ws_0_6");
        addBundle("b_starter", "STARTER OPS PACK", RARE, "Midnight Matte on all guns + Desert Tan SCAR",
                "ws_0_1", "ws_1_1", "ws_2_1", "ws_3_1", "ws_4_1", "ws_3_2");
        addBundle("b_neon", "NEON CYBER BUNDLE", LEGENDARY, "Neon Cyber canopy + Neon Cyber on all 5 guns",
                "chute_3", "ws_0_9", "ws_1_9", "ws_2_9", "ws_3_9", "ws_4_9");
    }

    private void addBundle(String id, String name, int rarity, String desc, String... parts) {
        int sum = 0;
        for (String p : parts) { Item it = byId(p); if (it != null) sum += it.price; }
        Item b = new Item(id, CAT_BUNDLE, name, rarity, Math.round(sum * 0.75f / 10f) * 10, 0, 0, desc);
        b.bundle = parts;
        items.add(b);
    }

    /** later systems (outfits, pets) register their catalog here */
    public Item add(String id, int cat, String name, int rarity, int price, int a, int b, String desc) {
        Item it = new Item(id, cat, name, rarity, price, a, b, desc);
        items.add(it);
        return it;
    }

    public Item byId(String id) {
        for (Item it : items) if (it.id.equals(id)) return it;
        return null;
    }

    public List<Item> list(int cat, int rarityFilter, int weaponFilter) {
        List<Item> out = new ArrayList<Item>();
        for (Item it : items) {
            if (it.cat != cat) continue;
            if (rarityFilter >= 0 && it.rarity != rarityFilter) continue;
            if (cat == CAT_WSKIN && weaponFilter >= 0 && it.a != weaponFilter) continue;
            out.add(it);
        }
        return out;
    }

    // ---------------------------------------------------------------- ownership / equip
    public boolean owns(Item it) {
        switch (it.cat) {
            case CAT_HERO: return gs.ownsHero(it.a);
            case CAT_CHUTE: return (gs.ownedSkins & (1 << it.a)) != 0;
            case CAT_BUNDLE: { for (String p : it.bundle) { Item q = byId(p); if (q != null && !owns(q)) return false; } return true; }
            default: return owned.contains(it.id);
        }
    }

    public boolean equipped(Item it) {
        switch (it.cat) {
            case CAT_HERO: return gs.playerHuman == it.a;
            case CAT_CHUTE: return gs.chuteSkin == it.a;
            case CAT_WSKIN: return wskinEquipped[it.a] == it.b;
            default: return isEquippedExtra(it);
        }
    }

    /** hook for outfits / pets (set by those systems) */
    public interface Equipper { boolean isEquipped(Item it); void equip(Item it); }
    public final List<Equipper> equippers = new ArrayList<Equipper>();
    private boolean isEquippedExtra(Item it) { for (Equipper e : equippers) if (e.isEquipped(it)) return true; return false; }

    public int equippedSkin(int w) { return w >= 0 && w < 5 ? wskinEquipped[w] : 0; }

    public int price(Item it) {
        int d = dealDiscount(it);
        return d > 0 ? Math.round(it.price * (100 - d) / 1000f) * 10 : it.price;
    }

    /** 0 ok, 1 already owned, 2 not enough gems */
    public synchronized int buy(Item it) {
        if (owns(it)) return 1;
        int pr = price(it);
        if (gs.gold < pr) return 2;
        gs.gold -= pr;
        grant(it);
        equip(it);
        save();
        return 0;
    }

    private void grant(Item it) {
        switch (it.cat) {
            case CAT_HERO: gs.ownedHeroes |= 1 << it.a; break;
            case CAT_CHUTE: gs.ownedSkins |= 1 << it.a; break;
            case CAT_BUNDLE: for (String p : it.bundle) { Item q = byId(p); if (q != null && !owns(q)) grant(q); } break;
            default: owned.add(it.id);
        }
    }

    public void equip(Item it) {
        if (!owns(it)) return;
        switch (it.cat) {
            case CAT_HERO: gs.buyOrSelectHero(it.a); break;
            case CAT_CHUTE: gs.equipChute(it.a); break;
            case CAT_WSKIN: wskinEquipped[it.a] = it.b; break;
            case CAT_BUNDLE: for (String p : it.bundle) { Item q = byId(p); if (q != null && q.cat != CAT_HERO) equip(q); } break;
            default: for (Equipper e : equippers) e.equip(it);
        }
        save();
    }

    public void unequipWeaponSkin(int w) { if (w >= 0 && w < 5) { wskinEquipped[w] = 0; save(); } }

    public void save() {
        SharedPreferences.Editor e = sp.edit();
        e.putStringSet("store_owned", new HashSet<String>(owned));
        for (int w = 0; w < 5; w++) e.putInt("wskin_" + w, wskinEquipped[w]);
        e.putInt("gold", gs.gold).putInt("owned_heroes", gs.ownedHeroes).putInt("owned_skins", gs.ownedSkins).putInt("chute_skin", gs.chuteSkin);
        e.apply();
    }

    // ---------------------------------------------------------------- daily deals + free gems
    public static int today() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

    private int dealDay = -1;
    private final List<Item> deals = new ArrayList<Item>();
    private final List<Integer> dealOff = new ArrayList<Integer>();

    public List<Item> deals() {
        int d = today();
        if (d != dealDay) {
            dealDay = d; deals.clear(); dealOff.clear();
            Random r = new Random(d * 7919L);
            List<Item> pool = new ArrayList<Item>();
            for (Item it : items) if (it.cat == CAT_WSKIN || it.cat == CAT_CHUTE || it.cat == CAT_OUTFIT || it.cat == CAT_PET) pool.add(it);
            for (int k = 0; k < 4 && !pool.isEmpty(); k++) {
                Item it = pool.remove(r.nextInt(pool.size()));
                deals.add(it); dealOff.add(new int[]{30, 40, 50, 35}[k]);
            }
        }
        return deals;
    }

    public int dealDiscount(Item it) {
        deals();
        int i = deals.indexOf(it);
        return i >= 0 ? dealOff.get(i) : 0;
    }

    public static final int DAILY_GEMS = 200;
    public boolean canClaimDaily() { return sp.getInt("daily_claim", 0) != today(); }
    public boolean claimDaily() {
        if (!canClaimDaily()) return false;
        gs.gold += DAILY_GEMS;
        sp.edit().putInt("daily_claim", today()).putInt("gold", gs.gold).apply();
        return true;
    }

    /** seconds until the next local midnight (deals + free gems reset) */
    public static int secondsToReset() {
        Calendar c = Calendar.getInstance();
        return 86400 - (c.get(Calendar.HOUR_OF_DAY) * 3600 + c.get(Calendar.MINUTE) * 60 + c.get(Calendar.SECOND));
    }

    public int ownedCount(int cat) { int n = 0; for (Item it : items) if (it.cat == cat && owns(it)) n++; return n; }
    public int count(int cat) { int n = 0; for (Item it : items) if (it.cat == cat) n++; return n; }
}
