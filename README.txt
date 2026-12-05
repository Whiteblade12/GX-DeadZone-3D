GX Dead Zone v3.0 — TRUE 3D TACTICAL OPS (OpenGL ES 2.0)
========================================================
100% Pure Java  •  Zero External Assets / Downloads  •  Hardware-Accelerated 3D

MAJOR UPGRADE IN v3.0 (True 3D OpenGL ES 2.0 Rewrite):
  * REAL 3D GRAPHICS ENGINE (OpenGL ES 2.0 + Custom GLSL Shaders):
      - Replaced the 1992 flat raycaster with real-time 3D polygon rendering.
      - Per-pixel Blinn-Phong specular highlights, hemisphere sky/ground ambient,
        4 dynamic point lights (including real-time muzzle flash lighting!),
        baked per-vertex Ambient Occlusion (AO), trilinear mipmapped 256x256
        materials, and procedural twilight/industrial 3D skyboxes.
  * SCULPTED 3D HUMAN CHARACTERS & 12-JOINT ANIMATION:
      - Smooth curved 3D anatomy (cranium, jawline, neck, plate-carrier vest,
        mag pouches, ballistic helmets/visors, biceps, elbows, carbon-knuckle
        gloved hands, thighs, kneecaps, calves, and combat boots).
      - Realistic 2-bone knee-bending stride, sprint lean, tactical strafing,
        two-handed rifle aiming, machete slashes, hit flinch, and 3D ragdoll-style
        collapse onto the floor with soft ground contact shadows.
      - 3 Human Hostile Classes: Mercenary Raider, Spec-Ops Soldier, Juggernaut.
  * HIGH-DETAIL 3D FIRST-PERSON GUNS + TACTICAL GLOVED HANDS:
      - Depth-separated 3D viewmodel pass (never clips into walls!).
      - M9A3 Tactical Pistol (tritium green sights, laser module, blowback slide).
      - M870 Tactical Breacher Shotgun (side-saddle shells, animated pump action).
      - MK18 Mod-1 Carbine (3D Holographic Red-Dot Sight, quad rail, moving bolt).
      - 3D spinning brass shell casings, 3D bullet tracers, 3D star muzzle flash.
  * 3 SELECTABLE 3D TACTICAL LOCATIONS:
      1. OUTPOST ALPHA  - Dusk Military Bastion (courtyards, bunkers, watchtowers)
      2. BIO-LAB SEC-7  - Classified Research Wing (clean labs, steel airlocks)
      3. IRON FOUNDRY   - Heavy Smelter Complex (furnace glow, industrial bays)
      - Multi-height 3D buildings with roofs, concrete plinths, parapets, steel
        rafters, glowing ceiling lamps, and framed 3D doorways!
  * INTERACTIVE 3D TACTICAL LOBBY:
      - Live 3D Tier-1 Operator standing on a lit turntable holding your gun!
      - Drag center screen to rotate your 3D Operator 360 degrees.
      - Tap Location Cards to switch the live 3D map behind your Operator.
      - Tap Armory Tabs (Pistol / Shotgun / Carbine) to inspect each 3D gun.
      - Responsive DEPLOY (Play), HOW TO PLAY, and BACK buttons in native view coords.

CONTROLS:
  * Left side: Floating virtual thumbstick (move & strafe)
  * Right side drag: Full 3D look (360 horizontal + vertical up/down for HEADSHOTS!)
  * FIRE button: Hold to shoot (slide thumb while holding FIRE to track targets!)
  * Weapon Bar / SWAP: Switch between M9 Pistol, M870 Shotgun, and MK18 Carbine

SOURCE FILES (src/com/godex/gxfps/):
  * GameActivity.java - Fullscreen host layering HudView over OpenGL GameView
  * GameView.java     - OpenGL ES 2.0 3D renderer, GLSL shaders, skeletal animation
  * MeshBuilder.java  - Procedural 3D character, weapon, prop & VFX mesh generator
  * WorldBuilder.java - Multi-height 3D compound architecture, roofs, doors & AO
  * Textures.java     - 256x256 procedural PBR-style albedo + specular textures
  * GameState.java    - 3D ballistics, headshots, AI, waves, tracers, shells
  * HudView.java      - Interactive 3D Lobby UI, radar, vitals & touch controls
  * Level.java        - 3 BFS-verified 24x24 tactical maps, spawns, pickups & props
  * SoundEngine.java  - Real-time procedural gunfire, footsteps, impacts & ambience
