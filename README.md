# Bharat Battle Royale by GX Studio (v10.1)

A **True 3D OpenGL ES 3.0** Android battle-royale shooter (`com.godex.gxfps`) by **GX Studio**, inspired by Free Fire and BGMI.

- Pure Java. The APK is self-contained, so all maps, models, animations, textures, music and SFX ship inside it with no runtime downloads.
- **v8 swaps the old Erangel island for a hand-built 2 x 2 km map of INDIA**, with 33 real cities and 33 street-food stalls.

| Plane over India | Freefall over the coast |
|---|---|
| ![plane](screenshots/v8_01_plane_over_india.jpg) | ![freefall](screenshots/v8_02_freefall_india.jpg) |
| **Full map: BHARAT, labelled INDIA** | **Eat local food: Mumbai vada pav** |
| ![map](screenshots/v8_03_bharat_map.jpg) | ![eat](screenshots/v8_04_eat_vada_pav.jpg) |
| **Food buff: speed boost** | **Taj Mahal, Agra** |
| ![buff](screenshots/v8_05_speed_boost.jpg) | ![taj](screenshots/v8_06_taj_mahal.jpg) |
| **Vada pav stall, Mumbai** | **India Gate and Qutub Minar, Delhi** |
| ![stall](screenshots/v8_07_food_stall_mumbai.jpg) | ![delhi](screenshots/v8_08_india_gate_qutub.jpg) |
| **Golden Temple, Amritsar** | **ISRO launch pad, Sriharikota** |
| ![gt](screenshots/v8_09_golden_temple.jpg) | ![isro](screenshots/v8_10_isro_launchpad.jpg) |
| **Charminar, Hyderabad** | **Statue of Unity, Kevadia** |
| ![charminar](screenshots/v8_11_charminar.jpg) | ![sou](screenshots/v8_12_statue_of_unity.jpg) |

<p align="center"><img src="art/app_icon_512.png" width="160" alt="Bharat Battle Royale app icon"/></p>

## What's new in v10.1: every road and bridge checked and rebuilt

Every road and bridge on the Bharat map was checked with a new audit tool (`tools/qa/audit_roads.py`). It found **65 dead-end roads, 15 stretches of road over water with no bridge, 42 broken "box" bridges, 8 bridges standing on dry road and 8 duplicate bridges**. A new repair pass (`tools/bake/fix_roads.py`, now run automatically at the end of `gen_bharat.py`) fixes all of them:

- **No dead ends.** Junction end points that the old export dropped are restored, and every road end is snapped onto the road it meets. Coastal town streets that ran into the sea are joined by smooth land-only link roads that avoid buildings (for example the Mumbai seafront). Leftover stubs are trimmed back to their junction. Result: **0 dead ends**.
- **Bridges follow their road.** There are 47 bridges, each a 2 m polyline that follows the road over real water only. The deck starts level with the approach road, rises at most 10 % to clear the water and never sinks into the bank. Where one bank is a cliff, the deck either continues as a viaduct on piers or the high bank is cut back.
- **What a bridge looks like.** The asphalt, edge lines and centre line now carry straight across the bridge. Each bridge has a concrete deck and side beams, a low wall with a steel post-and-rail barrier, and two-column piers with a cap beam. The barrier opens wherever another road joins the bridge.
- **Moving on bridges.** Players, bots and every vehicle can now walk or drive across, and the barriers stop you falling off. In v10, vehicles dropped into the river under bridges. Boats cannot pass under low decks.
- **Map images match the roads.** The terrain colour map and the minimap were repainted to match: removed stubs are painted over and the new link roads are painted in.
- **No new road clashes.** No buildings, landmarks or walls are on any road (audit: `building_on_road: 0`).

| Audit before and after (red = dead end, cyan = no bridge, magenta = bridge) | |
|---|---|
| ![audit](screenshots/v101_audit_before_after.jpg) | |
| **Walking across a highway bridge** | **Jeep driving across a river bridge** |
| ![walk](screenshots/v101_bridge_walk.jpg) | ![jeep](screenshots/v101_jeep_on_bridge.jpg) |
| **Viaduct piers seen from the river bank** | **Varanasi: bridges meeting over the Ganga** |
| ![piers](screenshots/v101_viaduct_piers.jpg) | ![junction](screenshots/v101_varanasi_junction.jpg) |

## What's new in v10.0: 20 Blender heroes, Blender vehicles, gorilla Rakshas, ziplines

| 20 heroes with 1 active skill each (Gold Royale shop) | Hero skill button with a cooldown |
|---|---|
| ![heroes](screenshots/v10_01_heroes_screen.jpg) | ![skill](screenshots/v10_08_hero_skill_cooldown.jpg) |
| **Driver now visible in the seat (open-top jeep)** | **Rider seated on the motorcycle** |
| ![jeep](screenshots/v10_02_jeep_driver_visible.jpg) | ![moto](screenshots/v10_03_moto_rider_visible.jpg) |
| **15 vehicles rebuilt in Blender (interiors and glass)** | **Clear-coat paint shader and the vehicle row** |
| ![vehicles](screenshots/v10_04_blender_vehicles.jpg) | ![showroom](screenshots/v10_11_clearcoat_showroom.jpg) |
| **Gorilla Rakshas in-game** | **Gorilla Rakshas Blender model** |
| ![gorilla](screenshots/v10_05_gorilla_rakshas_ingame.jpg) | ![gorilla blender](screenshots/v10_06_gorilla_rakshas_blender.jpg) |
| **Ziplines between major cities** | **Bots fight each other (100 → 57 alive, 0 player kills)** |
| ![zip](screenshots/v10_07_zipline_ride.jpg) | ![bots](screenshots/v10_09_bots_fight_each_other.jpg) |

![faces](screenshots/v10_10_hero_faces_blender.jpg)

### Characters: better faces and muscles, and 20 heroes
- 20 new MPFB/MakeHuman humans, built in Blender 4.2 by `tools/blender/gen_characters.py`. Each has a muscular body, a detailed face, beards and moustaches, hair, an outfit and an LOD1.
- Hero names: Ramesh, Mahesh, Alok, Akash, Pankaj, Sunil, Sushil, Manoj, Reyansh, Sanjay, Mahendra, Jhonny, Vikram, Arjun, Gurpreet, Rohit, Priya, Anjali, Meera and Kavya.
- **Each hero has one active skill on a cooldown button**: Desi Ilaaj heal, Iron shield, Langar Seva, Rush, Smoke, Leap, Scan (bots shown on the minimap), Maya decoy, Ghost, Bijli stun and Brahmastra artillery.
- **Ramesh, Alok, Pankaj and Priya are free.** The rest cost 450–1200 Gold Royale, earned in matches.
- The HEROES screen shows Blender-rendered portraits and a 3D preview. Heroes are lazy-loaded so RAM stays low.

### Vehicles: new structure and shaders, and a visible driver
- All 15 vehicles were rebuilt in Blender by `tools/blender/gen_vehicles.py`.
  - Bevelled bodies with wheel arches, door lines, grilles, lights, plates and mirrors.
  - **Full interiors**: seats, dashboard and steering wheel.
  - **Separate see-through tinted glass.**
  - New wheels with tread.
  - Indian vehicles: kaali-peeli taxi, green-and-yellow auto tempo, a painted goods truck with a "Horn OK Please" board, a Bullet-style motorcycle and an open-top 4x4.
- **Fixed the driver becoming invisible.** Your hero now sits in the driver seat:
  - car, bike and cycle poses, with pedalling on the cycle;
  - the tank commander stands in the hatch.
- New **clear-coat paint shader**, with a Fresnel sky reflection and a sun glint.
- The EXIT button moved off-centre so it no longer hides the driver.

### Gorilla Rakshas
- The Rakshas is now a 4.6 m Blender **giant silverback gorilla** (`tools/blender/gen_gorilla.py`), with horns, tusks, glowing eyes, a red tilak and war paint.
- It is animated in code:
  - knuckle-walking,
  - rearing up into a **two-fist ground smash**,
  - **beating its chest** when it roars.
- It has a new **fur shader**: wrap lighting, back-lit sheen and strand noise.

### Bharat map
- **Roads repaired.** 607 buildings were re-placed with **0 on roads**.
- **10 ziplines between major cities**, carried by Blender 19 m lattice towers:
  - Delhi–Agra, Agra–Jaipur and Jaipur–Kota;
  - Mumbai–Goa and Mumbai–Ahmedabad;
  - Lucknow–Varanasi and Delhi–Lucknow;
  - Hyderabad–Bengaluru and Bengaluru–Chennai;
  - Kolkata–Patna.
- How a ride works:
  - walk up to a tower and tap ZIPLINE;
  - the winch lifts you up and you ride the cable;
  - tap JUMP to drop off mid-line.
- Cables show on the minimap.

### AI, graphics and performance
- **Bots now fight each other, not only you.** Each bot picks the nearest threat, which can be another bot, a squad or you.
- **Frustum culling** was added for vehicles, bots, landmarks, deco and the Rakshas, which cuts lag on the Bharat map.
- New material modes (paint and fur) were added to the lit shader.

## What's new in v9.0: Blender characters, real trees and roads, no getting stuck

| Forest of Blender trees, with leafy shadows | New 3D roads with lane markings |
|---|---|
| ![forest](screenshots/v9_01_forest_blender_trees.jpg) | ![roads](screenshots/v9_02_new_roads.jpg) |
| **New realistic soldier in the lobby** | **Tree LOD0 (top) and LOD1 (bottom), rendered in Blender** |
| ![lobby](screenshots/v9_03_lobby_new_soldier.jpg) | ![trees](screenshots/v9_04_blender_trees_lods.jpg) |

### Six new realistic soldiers made in Blender
- New human characters built in **Blender 4.2 + MPFB 2 (MakeHuman, CC0)** and re-rigged onto the game's existing animations. They replace the single old soldier everywhere: player, lobby and all 99 bots.
  - **Para SF** in woodland camo, with helmet, plate carrier and backpack.
  - **Sikh Jawan** with turban and beard, in olive.
  - **NSG Black Cat** in all black, with helmet.
  - **Desert Commando** in desert camo, with helmet and shemagh.
  - **Woman Para Commando** in woodland camo, with the maroon para beret.
  - **CRPF Jawan** in khaki, with beret and moustache.
- Each character has a 12k-triangle near model and a 3.8k-triangle far model. The far model is used beyond 16 m (12 m on low-end phones) and for shadows.
- Low-RAM phones (under about 4.6 GB) load 512 px character textures instead of 1024 px.

### Detailed trees and bushes (also made in Blender)
- **Six species:** neem, peepal, banyan (with hanging aerial roots), chir pine, coconut palm and undergrowth bushes.
- **Built like real trees:** branching bark trunks with alpha-tested leaf cards, and they cast leafy shadows.
- **Three detail levels:** full detail up close, about a quarter of the triangles at mid range, and a 4-triangle impostor in the distance. Shadows always use the cheap mid-range version.
- **New foliage shader:** branch sway, leaf flutter, and sunlight shining through the leaves.
- About 2,000 bushes are scattered around trees, kept off roads. They are visual only, so they never block you.

### Roads fixed
- Roads used to be only paint on the blurry map texture, so they looked broken.
- Every highway, state road and town street is now a real 3D asphalt surface that follows the ground.
  - Highways and state roads get gravel shoulders and white edge lines.
  - Highways have a yellow dashed centre line; state roads have a white one.
- Roads are streamed in per area, so they cost almost nothing far away.

### No more getting stuck or walking into rocks
- **Rocks:** colliders now match the rock models, and you can walk up and over boulders instead of clipping into them.
- **Player:** you slide around corners. If you are ever inside something, you are freed automatically, and if you can't move in any direction for 2 seconds you are moved to the nearest free spot.
- **Bots:** they detect when they are stuck and walk around the obstacle.
- **Vehicles:** getting out always puts you in a free spot.

### Budget phones (4 GB RAM or less)
- Smaller textures for trees and characters, cheaper shadows and shorter tree and bush draw distances on low-end devices.

## What's new in v8.1: stability and app icon

### Crash and freeze fixes
- **Crash safety net:** a rare error in a single frame, HUD draw, touch event or the background building-streaming thread no longer kills the match. That one frame is skipped and the game keeps running.
- **Crash reports:** if the app does crash, the stack trace is saved on the phone (`files/last_crash.txt`, logcat tag `GXCRASH`). It appears as a red line at the bottom of the lobby on the next launch, so the exact cause can be reported and fixed.
- **Less memory on mid-range phones:** phones with less than about 7 GB RAM now load the 2048 x 2048 BHARAT map texture instead of 4096 x 4096. This saves about 70 MB of GPU memory, which reduces the chance of Android killing the game mid-match.
- **GPU leak fix:** when a building chunk was re-streamed before its first build finished, the old GPU buffers were never freed. They are now.
- **Tested** on the emulator: a full fast-forwarded match ran through the Rakshas awakening, zone reveal, first and second shrink and 85 bot deaths with no crash, no freeze and flat memory (about 95 MB).

### No more ocean drops
- The plane route now picks the line with the most mainland under it.
- **Auto-jump** fires before the route leaves land. Bots also jump only over land.
- **Auto-glide:** if you don't steer during freefall or the parachute, you glide to the nearest city.

| Auto-glide into Guwahati | Landed next to the Assam tea stall |
|---|---|
| ![glide](screenshots/v81_auto_glide_guwahati.jpg) | ![landed](screenshots/v81_landed_at_stall.jpg) |

### New app icon
- A commando in a saffron scarf with a glowing map of India and a gold GX Studio emblem.
- Ships as an adaptive icon (round, squircle and legacy versions) for all screen densities.

## What's new in v8.0: the BHARAT map

### A 2 x 2 km map shaped like India
- The 4 km Erangel-X island is replaced by **BHARAT**, a 2 x 2 km map traced from India's real outline (lat/lon projected onto the map).
  - It includes Kashmir and Ladakh, the Northeast, Kutch, the Kerala coast, and the **Andaman islands** in the Bay of Bengal.
- **Real geography:**
  - The snow-capped **Himalaya** wall runs across the north.
  - The **Thar desert** lies in Rajasthan and the green **Ganga plains** stretch across the north.
  - The **Deccan plateau** fills the south and the **Western Ghats** run along the west coast.
  - Seven rivers cross the map: Indus, Ganga, Yamuna, Brahmaputra, Narmada, Godavari and Krishna.
  - 27 bridges and a highway network link the cities.
- **33 cities at their real relative positions**, each with its own size and buildings:
  - **North:** Delhi, Agra, Jaipur, Kota, Jaisalmer, Pokhran, Amritsar, Srinagar, Leh, Manali.
  - **East:** Lucknow, Varanasi, Patna, Kolkata, Guwahati, Imphal.
  - **West and central:** Ahmedabad, Kevadia, Kandla Port, Mumbai, Nagpur, Indore.
  - **South:** Hyderabad, Goa, Bengaluru, Chennai, Kochi, Madurai, Kanyakumari, Puri, Vizag, Jharia Mines, Port Blair.
- **Labels:** the map is labelled **INDIA**, with ARABIAN SEA, BAY OF BENGAL, INDIAN OCEAN, HIMALAYAS, THAR, DECCAN and ANDAMAN marked. City and food names appear on both the minimap and the full map.
- **Map contents:** 689 buildings, about 2,900 trees (including coastal palms), 198 vehicles, 33 GX Shop terminals, 69 hidden stashes and about 2,700 ground loot pickups.

### 15 Indian landmarks (procedural 3D, with collision)
- Taj Mahal, India Gate, Qutub Minar, Gateway of India, Charminar, Golden Temple (with its sarovar), Hawa Mahal, Statue of Unity, the ISRO rocket launch pad, a South Indian gopuram, the Shanti Stupa, Jagannath Temple and Victoria Memorial.
- Also included: the Bhoot Bangla haunted house (with its Rakshas) and a GX Studio statue.

### Street-food stalls: eat to heal and get a boost
Every city has a colourful stall with a striped canopy, sign board and benches.
- Walk up to a stall and tap **EAT** to heal and gain a **60-second buff**.
- Each stall then needs **75 s** of cooking time before you can eat there again.
- Active buffs show as a pill above the health bar, and the full map counts the dishes you've eaten.

| Buff | Effect | Example dishes |
|---|---|---|
| SPEED BOOST | +25% run speed | Mumbai vada pav, Kota kachori, Varanasi paan, Bengaluru dosa, Chennai idli sambar, Assam tea, Nagpur santra |
| IRON BELLY SHIELD | -35% damage taken | Delhi chole bhature, Jaipur dal baati, Patna litti chokha, Hyderabad biryani, Lucknow kebab, Amritsar kulcha and lassi |
| HEALTH REGEN | +3 HP every second | Ahmedabad jalebi fafda, Agra petha, Kolkata rosogolla, Goa fish curry, Kochi sadhya, Leh momos, Srinagar kahwa |
| SUPER JUMP | jumps 2x higher, no fall damage | Manali maggi, Kevadia dhokla, Kanyakumari murukku |

Heal amounts range from +20 HP (paan) to +60 HP (Hyderabadi biryani).

### Tuned for the smaller map
- The plane now flies at 420 m and 62 m/s.
- The zone has 8 faster phases, starting with a 600 m radius.
- Kiosks, stalls, vehicles and loot are kept clear of monument footprints.
- Roads blend smoothly into city pads.

## v7.0 features (still included, now on the BHARAT map)

### Bosses, vehicles, money and grenades
- **2 Rakshas bosses:** Indian mythic demons (Maha-Rakshas Kumbh and Rakshas Raktabeej), 4.6 m tall with spiked clubs.
  - They awaken at random spots 2 minutes into the match with a roar and a screen-wide warning.
  - They hunt the player and bots, wind up ground-smashing club attacks and leap across the map.
  - They smash vehicles and shield walls.
  - Each has a boss HP bar and a minimap marker. Killing one pays **+250 gold**.
- **196 vehicles across 15 types:**
  - 4x4 jeep, pickup, car, sports car, kaali-peeli taxi, police car, ambulance (with flashing light bars).
  - Truck, bus, tempo (auto-rickshaw), cycle, motorcycle, armored monster, **battle tank** (with a cannon), **speed boat**.
  - Placement: parked in every town and along the roads, tanks and armored trucks at the military base and prison, and boats on the coast.
- **Vehicle physics:**
  - Oriented-box collision; two-wheelers lean and boats bob.
  - Damaged vehicles smoke. Destroyed ones explode into burnt-out wrecks.
- **Money and shops:**
  - **Coins** come from kills (+40, or +60 for a headshot), ground coin loot and hidden stashes.
  - Spend them at the **GX Shop terminal** in every town on guns, ammo, medkits, Lv.3 armor, shield walls, grenades, vehicles (motorcycle up to a battle tank) and **airdrop calls**.
- **Hidden stashes:** glowing treasure chests tucked beside trees and rocks around every POI, with common, rare and legendary tiers.
- **Frag and smoke grenades:** a throw button with a frag/smoke swap. Grenades bounce and roll. Frags explode with falloff damage. Smoke makes a thick cloud that blocks bot line of sight.
- **New landmarks:**
  - **Bhoot Bangla:** a haunted dark-brick mansion with a graveyard, crypt, coffins, skull posts, jack-o'-lanterns, fire baskets, floating ghosts and legendary stashes.
  - **GX Victory Statue:** a 16 m golden soldier on a hill with an AWM at its feet.
- **Starting kit:** every Classic drop starts with **10 shield walls, 5 medkits, 2 frags and 2 smokes**.
- **More ground loot:** nearly every building spot has gear, often with ammo and a bonus item, and more loot lies on the streets of every POI.

### Lobby
- **Gold Royale lucky draw:** spin the 8-slot prize ring for 100 gold to win premium parachutes or gold. A wardrobe lets you equip any parachute you own.
- **Gold** is earned every match: coins earned / 4, + 15 per kill, + 300 for a win (60 otherwise), + 250 per Rakshas.
- **Premium parachutes:** a new 13-cell ram-air canopy with airfoil thickness, ribs, stabilisers, cascaded lines and risers, and an inflation overshoot.
  - 5 skins: GX Classic, Royal Gold, Tiranga, Neon Cyber and Rakshas Inferno.

### Fixes and feel
- **Joystick:** dragging left now moves left (the inverted strafe is fixed). Direction changes are smoother.
- **Erangel lag:** lots of work went into frame time:
  - **Render scale:** adaptive resolution with 540, 720 and 900 tiers.
  - **Culling:** distance and frustum culling for loot, vehicles and shadows. Terrain and far building proxies past the fog are culled, and low/medium quality uses a denser fog.
  - **Quality tiers:** vegetation tiers by quality, and normal maps only on high.
  - **CPU savings:** fog uniforms are computed once per frame, and distant bot AI is time-sliced.
- **Branding:** the game is now **Bharat Battle Royale by GX Studio**, with the GX Studio logo on the loading screen too.

## v6.0 features (still included)

### Erangel-X: a 4 × 4 km streamed island with 100 players (replaced by BHARAT in v8)
- **Terrain:** a 4096² heightmapped terrain with hills, a river, lakes and a warped coastline, plus 2 bridges and a road network.
- **World objects:** 938 buildings in towns, a military base, a school and villages, plus about 13,000 trees and 2,700 rocks.
- **Streaming and LOD:** terrain chunks stream around the camera with 4 levels of detail. Building interiors and detail stream in from a worker thread.
- **Full match flow:**
  - **C-130-style plane:** fly the route and jump whenever you choose.
  - **Freefall:** push forward to dive.
  - **Parachute:** auto-deploys at low altitude, then steer to your target.
  - **Landing:** you land at terrain height.
- **100 players:** real 3D bots fight around you, and distant battles are simulated. You get a live kill feed and an "ALIVE" counter.
- **Zone and airdrops:** the safe zone is revealed, then shrinks in phases with damage outside it. Airdrops arrive with smoke and can be opened.
- **Bots** deal much less damage than in v5.

### Startup and lobby
- **Startup sequence:** a GX Studio logo splash with intro music, then a loading screen with rotating tips, art and its own BGM.
- **Premium lobby:**
  - A live 3D soldier stands on a hangar platform; drag to rotate him.
  - A weapon showcase lets you pick the gun he holds.
  - Chamfered game-style tiles, a gold **START** button, and a mode select with art cards.

### Controls (BGMI-style movement)
- **Floating joystick:** it follows your thumb past its edge, with a small deadzone and smooth acceleration and deceleration.
- **Sprint lock:** push the stick up into the lock zone for auto-sprint.
- **Fire-drag aim:** drag on a fire button to aim while you shoot.
- **Aiming down sights** switches to a first-person sight picture, as in BGMI and FF.
- **FF-style scope overlays:** a 2x lens on the SCAR, an 8x lens with range marks on the AWM, and a red dot on the other weapons.
- **Customizable HUD:**
  - Drag any of the 11 controls.
  - Resize each control and set the global opacity.
  - Reset or save your layout.

### GX Shield Wall (replaces the Gloo Wall)
- Minecraft-style stone blocks burst up out of the earth with a violent overshoot, rumble and ember cracks.
- "**GX STUDIO**" glows on both faces.

### Modes
- **Classic (BHARAT 2 x 2 km, 100 players):** the full battle-royale match described above (on the Erangel-X island before v8).
- **Team Deathmatch (4v4):** the first team to 20 kills wins.
- **Survival:** endless enemy waves.
- **Training Ground:** infinite ammo, all weapons and target dummies.
- **LAN Party (same Wi-Fi or hotspot, up to 8 players, no internet):**
  - The host picks **4v4 TDM** (bots top up BRAVO) or **Squad BR with bots**.
  - Other players see the game in "Games nearby" and join.

### End screens
- **BRAVO WIN!** on victory and **OOPS!** on defeat.
- Both show rank, kills, damage, headshots and survival time.

### Settings
- Camera and ADS sensitivity, and your player name.
- Graphics: SMOOTH, BALANCED or ULTRA. ULTRA adds full shadows and a **2K HD texture set**, which applies on the next launch.
- FPS cap, and separate music and SFX volume.

### Audio
- 8 BGM tracks (intro, loading, menu, 2 battle themes, victory, defeat and a theme).
- 40+ OGG SFX, including:
  - Plane and wind loops, parachute opening and shield rise.
  - Crate opening and the airdrop landing.
  - Footsteps per surface (grass, concrete and wood) and UI sounds.

## Build

```bash
gradle assembleDebug --no-daemon   # AGP 7.4.2, compileSdk 34, minSdk 26, JDK 17
```

GitHub Actions (`.github/workflows/build-apk.yml`) builds the APK on every push to `main`. Offline asset bakers (animations, models, island generator) live in `tools/bake/`.

## Credits

See [CREDITS.md](CREDITS.md). Most assets are CC0 or MIT. The explosion SFX by Michel Baradari is CC-BY 3.0.
