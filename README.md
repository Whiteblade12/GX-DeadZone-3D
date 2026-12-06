# GX Dead Zone v6.0: Erangel-X Battlegrounds 3D

A **True 3D OpenGL ES 3.0** Android battle-royale shooter (`com.godex.gxfps`) by **GX Studio**, inspired by Free Fire and BGMI.

- Pure Java. The APK is self-contained (about 54 MB), so all maps, models, animations, textures, music and SFX ship inside it with no runtime downloads.

| Lobby | Loading |
|---|---|
| ![lobby](screenshots/v6_lobby.jpg) | ![loading](screenshots/v6_loading.jpg) |
| **Plane over Erangel-X** | **Freefall** |
| ![plane](screenshots/v6_plane.jpg) | ![freefall](screenshots/v6_freefall.jpg) |
| **Parachute** | **FF-style scope** |
| ![chute](screenshots/v6_parachute.jpg) | ![scope](screenshots/v6_scope.jpg) |
| **GX Shield Wall** | **Mode select** |
| ![shield](screenshots/v6_shield_wall.jpg) | ![modes](screenshots/v6_modes.jpg) |
| **HUD layout editor** | **LAN party** |
| ![hud](screenshots/v6_hud_editor.jpg) | ![lan](screenshots/v6_lan.jpg) |

## What's new in v6.0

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
