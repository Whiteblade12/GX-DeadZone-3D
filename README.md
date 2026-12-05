# GX Dead Zone v4.0 — Battlegrounds 3D (Free Fire Open-World Edition)

A pure-Java **True 3D OpenGL ES 2.0** Battle Royale & Clash TDM shooter inspired by **Garena Free Fire** (`com.godex.gxfps`), engineered with zero external runtime asset dependencies (100% procedural 256×256 mipmapped textures, sculpted multi-slice 3D human anatomy, analytic 2-bone arm IK, and synthesized audio).

## Key v4.0 Upgrades

1. **Multi-Story Open World (`72m × 72m` Bermuda Town) + 3 Modes**
   - **CLASSIC BR**: Large sunlit outdoor island with paved crossroads, trees, boulders, **7 enterable multi-story houses/towers/factory**, real 3D doorways & shoot-through windows, **12-step climbable staircases**, 2nd-floor balconies, walkable rooftops, shrinking **3D Blue Safe Zone**, and 25-survivor **`BOOYAH!`** progression.
   - **CLASH TDM**: Fast-paced `38m × 38m` symmetrical 2-story arena — instant competitive loadout (`SCAR` + `MP40` + `M1887` + `Lv.2 Armor` + `3 Gloo Walls`), respawns, **First to 20 Kills**.
   - **SURVIVAL WAVES**: Escalating squad waves across a `54m × 54m` town center with vehicles and ground loot.

2. **Driveable 3D Vehicles + Instant 3D Gloo Wall Shield + Armor**
   - **Vehicles**: Hop into the **4×4 Tactical Offroad Jeep** or **Monster Sports Pickup Truck** (`DRIVE` / `EXIT`), spinning & steering 3D wheels, `KM/H` speedometer, and high-speed roadkill knockdowns.
   - **Gloo Wall (`GLOO`)**: Instantly deploys a curved hexagonal cyan **3D crystal shield** that blocks bullets (`240 HP`), stops rushers, and can be jumped onto to climb roofs.
   - **Equipment & Arsenal**: Wearable **Lv.1–3 Ballistic Vests & Helmets** (visibly rendered on your 3D character!), **Medkits (`+HP`)**, and **5 iconic weapons**: `G18 Pistol`, `M1887 Shotgun`, `MP40 SMG`, `SCAR Rifle` (2x Red-Dot), and `AWM Sniper` (full **4x Telescopic Mil-Dot Scope**).

3. **Sculpted 3D Human Characters + Exact 2-Bone Analytic Arm IK + Smooth AI**
   - Smooth multi-ring lofted human anatomy, streetwear-tactical jackets, styled hair/caps/headsets/visors, cargo joggers, and high-top sneakers.
   - **Exact 2-Bone Law-of-Cosines Arm IK Solver**: both hands lock onto every weapon's pistol grip and forend handguard with zero floating across standing, running, crouching, jumping, and vertical aiming.
   - **Smooth Velocity-Interpolated Squad AI**: silky acceleration, shortest-arc yaw slerp, stair climbing onto 2nd floors, tactical crouch-peeking, and Safe Zone rotation.

4. **Pro Free Fire Custom HUD & Camera**
   - **Over-the-Shoulder 3rd-Person View (`TPP`)** with spring-arm wall-collision avoidance + instant **`TPP / FPP`** toggle.
   - **Jump**, **Crouch**, **Auto-Sprint (`RUN`)**, **Scope (`ADS` / `4x Sniper`)**, **Left Claw Fire + Right Drag-Headshot Fire**, **Gloo Wall**, **Medkit**, **Reload (`R`)**, and **Minimap Radar**.

## Building (`16 GB RAM` Gradle Profile)

```bash
gradle assembleDebug --no-daemon
```
Output APK: `build/outputs/apk/debug/GXDeadZone_FF-debug.apk`
