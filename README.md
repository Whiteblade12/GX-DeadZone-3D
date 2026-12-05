# GX Dead Zone v5.0 — Next-Gen Battlegrounds 3D (Free Fire-style)

A **True 3D OpenGL ES 3.0** Android battle-royale / TDM shooter (`com.godex.gxfps`), inspired by Garena Free Fire. Pure Java with a self-contained APK: all models, animations, textures and audio ship inside the app, with no runtime downloads.

| Lobby | In-match (TPP) |
|---|---|
| ![lobby](screenshots/v5_lobby.jpg) | ![game](screenshots/v5_game1.jpg) |

## What's new in v5.0 (complete overhaul of v4)

### Skeletal animation
- GPU-skinned human soldier (Mixamo rig, 22 bones, ~11k triangles, 4 uniform skins at 1024 px).
- 16 baked clips at 24 frames each, in rifle and pistol stances: Idle, Walk, Run, ADS, Crouch-Idle, Crouch-Walk, Jump, Death.
- Smooth cross-fades between clips, with an upper-body ADS layer.
- Spine/neck pitch aiming with recoil kick.
- Weapons are locked to the hand bones with 2-bone IK, so both hands stay on the grip and handguard.

### Graphics (GLES 3.0)
- Real-time sun shadows: 2048 PCF shadow map with texel snapping.
- Per-pixel lighting: specular, rim and hemisphere ambient, plus ACES tonemapping and fog.
- Procedural sky with clouds, an animated ocean with a sand shoreline, and wind-swept grass blades.
- Real 3D assets: 5 guns (USP, M1887, MP40, SCAR, AWM), a Kenney jeep and pickup with steering wheels, and palms, trees and crates.
- Multi-story enterable houses with hip roofs, cornices, window trims, balusters, 12-step stairs and balconies.
- 4x MSAA on real GPUs, with an automatic light profile on emulators and software GL.

### Audio
44.1 kHz stereo OGG SFX through `SoundPool` (per-weapon gunshots, headshot ding, hits, reloads, grass/hard footsteps synced to the gait, Gloo, heal, Booyah). Enemy gunshots are spatialized. BGM plays through `MediaPlayer`.

### HUD
- PNG icon buttons: Fire (claw layout, both sides), Scope 2x/4x, Jump, Crouch, Run, Gloo Wall, Medkit, Drive.
- 3D weapon silhouettes on the weapon card.
- Compass ribbon and Safe-Zone minimap.
- Floating damage numbers (headshots shown in red), kill-streak banners (DOUBLE / TRIPLE / MEGA KILL) and a 4x AWM scope overlay.

### Free Fire mechanics
- 3 modes: **Classic BR** (72×72 m), **Clash TDM** (38×38 m, first to 20) and **Survival** waves (54×54 m).
- Driveable vehicles, Lv.1–3 vest/helmet armor, curved Gloo Walls, TPP/FPP toggle and a shrinking safe zone.

## Build

```bash
gradle assembleDebug --no-daemon   # AGP 7.4.2, compileSdk 34, minSdk 26, JDK 17
```

GitHub Actions (`.github/workflows/build-apk.yml`) builds the APK on every push to `main`.

## Asset credits
- Soldier: three.js examples (MIT).
- Guns: Quaternius Ultimate Gun Pack (CC0).
- Vehicles: Kenney Car Kit (CC0).
- Props: CC0 low-poly packs.
