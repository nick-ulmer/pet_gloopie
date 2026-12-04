# Pet Gloopie — Android Kotlin Development Guide

> **Note:** `CLAUDE.md` remains untouched per owner request as the original Godot specification. This file (`GEMINI.md`) documents the native **Android (Kotlin + Jetpack Compose + Google Filament + SceneView)** implementation and how to evaluate, supply assets to, and prune its prototypes.

---

## 1. Architecture Overview (Three Prototypes in One App)

To maximize progress before real Palworld exports arrive, the app includes **three runnable 3D prototypes** behind a top-bar switcher so you can compare look, feel, performance, and ergonomics on your physical phone and prune later:

| Prototype Mode | Class | 3D Stack | Best For |
|---|---|---|---|
| **Pet World** *(Default)* | [`PetWorldFilamentViewport`](app/src/main/java/com/example/pet_gloopie/render/PetWorldFilamentViewport.kt) | Direct Filament `Engine` + `AssetLoader` + `ResourceLoader` + `Manipulator` | Multi-asset scenes (Pal + Scenic Diorama + Interactive 3D Props), pet roaming, tap-to-pet GPU picking, day/night lighting, and virtual-pet care loop. |
| **Filament Studio** | [`FilamentStudioViewport`](app/src/main/java/com/example/pet_gloopie/render/FilamentStudioViewport.kt) | Filament `ModelViewer` + `filamat-android` (`MaterialBuilder`) | Milestone 1 Viewer & Asset Inspection: timeline scrubbing, playback speed, crossfade blending slider, turntable spin, mesh/joint/morph diagnostics, and runtime custom shaders (`PBR Native`, `Toon Cel`, `Warm Rim`, `Aqua Holo`). |
| **SceneView DSL** | [`SceneViewViewport`](app/src/main/java/com/example/pet_gloopie/render/SceneViewViewport.kt) | `io.github.sceneview:sceneview:4.79.0` | Evaluating declarative Jetpack Compose `SceneView { ModelNode(...) DynamicSkyNode(...) }` ergonomics against direct Filament. |

### Shared Core Layers
- **Models & State (`model/PetModels.kt`)**: Immutable state containers for Pals, environments, animation clips, diagnostics, and pet stats.
- **Asset Pipeline (`assets/AssetCatalog.kt`)**: Automatically prioritizes real `.glb` / `.png` files in `app/src/main/assets/pals/` and falls back cleanly to rigged animated placeholders in `app/src/main/assets/placeholders/`. Also supports **on-device `.glb` imports** via the `+ .GLB` button (`OpenDocument` -> internal storage), so you can test new Blender exports straight on your phone without rebuilding an APK.
- **Dynamic Animation Mapper (`animation/AnimationClipMapper.kt`)**: Zero hardcoded clip names. Inspects `Animator.getAnimationName(i)` at runtime, infers semantic pet states (`IDLE`, `WALK`, `HAPPY`, `EAT`, `SLEEP`, `PLAY`, `WAVE`, `SPLASH`), sets sensible loop defaults, and persists per-Pal manual clip overrides via DataStore.
- **Virtual Pet Simulation (`game/PetGameEngine.kt`)**: Real-time hunger/mood/energy/affection/cleanliness decay (with 12h offline cap), sleep recovery, XP & leveling, interaction responses, and clock-driven day/sunset/night lighting calculations.
- **Persistence (`data/PetPreferencesRepository.kt`)**: Jetpack DataStore Preferences (`gloopie_pet_state`).
- **Capture Pipeline (`capture/ViewportCaptureManager.kt`)**: Live `PixelCopy` PNG snapshot capture from Filament/SceneView `SurfaceView` layers into app storage + `Pictures/GloopiePet` on Android 10+.

---

## 2. Asset Pipeline & Drop-In Instructions

### Bundled Placeholders (Working Out of the Box)
Generated via [`tools/generate_placeholder_glbs.py`](tools/generate_placeholder_glbs.py) into `app/src/main/assets/placeholders/`:
- `gloopie_placeholder.glb` — rigged 14-joint aquatic octopus with 7 clips (`Idle`, `Walk`, `Happy_Jump`, `Eat_Snack`, `Sleep_Curl`, `Wave_Greeting`, `Aqua_Splash`)
- `gloopie_primo_placeholder.glb` — rigged coral-gold Primo variant with 7 differently named clips (`Idle_Primo`, `Walk_Primo`, `Joy_Dance`, `Snack_Munch`, `Nap_Drift`, `Cheer_Wave`, `Bubble_Burst`) to verify dynamic clip mapping
- `env_meadow_placeholder.glb`, `env_beach_placeholder.glb` — stylized diorama stages grounded at `y = 0`
- `prop_berry_placeholder.glb`, `prop_ball_placeholder.glb` — interactive feed/play 3D props

### Dropping In Real Palworld Assets (Untracked by `.gitignore`)
1. Export Gloopie (`OctopusGirl`) and Gloopie Primo from Blender as binary **`.glb`** (`+Y up`, include armature/skinning, export all actions, include shape keys if present).
2. Drop files here (or test directly via the in-app `+ .GLB` picker):
   - `app/src/main/assets/pals/gloopie/gloopie.glb`
   - `app/src/main/assets/pals/gloopie/icon.png` *(optional)*
   - `app/src/main/assets/pals/gloopie_primo/gloopie_primo.glb`
   - `app/src/main/assets/pals/gloopie_primo/icon.png` *(optional)*
   - `app/src/main/assets/environments/custom/meadow.glb` *(optional CC0 diorama)*
   - `app/src/main/assets/environments/custom/beach.glb` *(optional CC0 diorama)*
3. The app automatically normalizes any imported `.glb`'s bounding box to ~`1.15m` height grounded at `y = 0` (mitigating Unreal Engine `cm` -> `m` 100x scale differences) and lists exact raw dimensions in the **Inspector** sheet (`Info` icon).
4. Note on Blender exports with external textures: always set Blender glTF export **Images -> Automatic / Embed** inside `.glb` so textures travel cleanly inside a single file.

---

## 3. Pruning Guide (When Ready to Simplify)

Once you test on your phone and drop in Gloopie's real `.glb`:
- **If you prefer Direct Filament (`Pet World` + `Filament Studio`)**: Remove `io.github.sceneview:sceneview` from `gradle/libs.versions.toml` & `app/build.gradle.kts`, delete `SceneViewViewport.kt`, and bump Filament to `1.81.1`.
- **If you prefer SceneView (`SceneView DSL`)**: Remove `ModelViewer` / `filamat-android` prototypes and build around `SceneViewViewport.kt` (optionally adding `io.github.sceneview:arsceneview` for AR desk mode).
- **If you keep Toon Cel shading (`filamat-android`)** for final production: Once happy with the shader code in `FilamentShaderLibrary.kt`, pre-compile `.mat` files offline with Filament's desktop `matc` tool and remove `filamat-android` to shrink APK size.

---

## 4. Can I Automate Godot Setup & Scene Generation If We Pivot Back?

**Yes — largely, with a couple of manual prerequisites:**
- **What can be automated from here:**
  - Creating the full Godot 4 project structure (`project.godot` configured for Mobile renderer + portrait viewport, `.gitignore`, `.gd` GDScript files for `orbit_camera.gd`, `viewer_ui.gd`, `pal_controller.gd`, `pal_import.gd` import post-script, `.gdshader` toon shaders, and text-based `.tscn` scene files).
  - Running headless Godot CLI checks/imports/exports (`godot --headless --import`, `godot --headless --export-release "Android" ...`) if `godot` is installed on the machine.
  - Using a Godot MCP server (`@coding-solo/godot-mcp`) once configured to launch debug sessions and read logs.
- **What still needs your manual setup or GUI check:**
  - Installing the Godot 4.6 editor + Android Export Templates (unless scripted via winget/download), pointing Godot Editor Settings at OpenJDK 17 & Android SDK (`C:\Users\NickUlmer\AppData\Local\Android\Sdk`), and visually inspecting final material slot assignments / lighting / camera framing in Godot's 3D viewport (since FModel/Blender exports often need quick visual verification).
