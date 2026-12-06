# Bharat Battle Royale by GX Studio (v7.0)

A **True 3D OpenGL ES 3.0** Android battle-royale shooter (`com.godex.gxfps`) by **GX Studio**, inspired by Free Fire and BGMI.

- Pure Java. The APK is self-contained (about 60 MB), so all maps, models, animations, textures, music and SFX ship inside it with no runtime downloads.

| Lobby | Gold Royale lucky draw |
|---|---|
| ![lobby](screenshots/v7_lobby.jpg) | ![gold royale](screenshots/v7_gold_royale.jpg) |
| **Rakshas at the Bhoot Bangla** | **Rakshas awakens (boss bar)** |
| ![rakshas](screenshots/v7_rakshas_bhoot_bangla.jpg) | ![awaken](screenshots/v7_rakshas_awakens.jpg) |
| **Premium parachute** | **Haunted graveyard** |
| ![chute](screenshots/v7_premium_chute.jpg) | ![graveyard](screenshots/v7_graveyard.jpg) |
| **GX Shop terminal (Pochinki)** | **Vehicles: city bus** |
| ![shop](screenshots/v7_gx_shop_kiosk.jpg) | ![bus](screenshots/v7_vehicles_bus.jpg) |
| **Smoke grenade** | **Map: shops and landmarks** |
| ![smoke](screenshots/v7_smoke_grenade.jpg) | ![map](screenshots/v7_map_landmarks.jpg) |

## What's new in v7.0: Bharat Battle Royale

### Erangel gets wild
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
- **Starting kit:** every Erangel drop starts with **10 shield walls, 5 medkits, 2 frags and 2 smokes**.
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

### Erangel-X: a 4 × 4 km streamed island with 100 players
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
- **Classic (Erangel-X, 100 players):** the full battle-royale match described above.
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
