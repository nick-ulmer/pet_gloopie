# Pet Gloopie — Android Kotlin Development Guide

> **Note:** `CLAUDE.md` remains untouched per owner request as the original Godot specification. This file (`GEMINI.md`) documents the native **Android (Kotlin + Jetpack Compose + Google Filament + SceneView)** implementation and how to evaluate, supply assets to, and prune its prototypes.

---

## 1. Architecture Overview (Three Prototypes in One App)

To maximize progress before real Palworld exports arrive, the app includes **three runnable 3D prototypes** behind a top-bar switcher so you can compare look, feel, performance, and ergonomics on your physical phone and prune later:

| Prototype Mode | Class | 3D Stack | Best For |
|---|---|---|---|
| **Pet World** *(Default)* | [`PetWorldFilamentViewport`](app/src/main/java/com/example/pet_gloopie/render/PetWorldFilamentViewport.kt) | Direct Filament `Engine` + `AssetLoader` + `ResourceLoader` + `Manipulator` + [`WorldNavigationController`](app/src/main/java/com/example/pet_gloopie/render/WorldNavigationController.kt) | Interactive toybox, 16m explorable islands with landmarks (`Nap Mat`, `Snack Stump`, `Tidepool`, `Play Ring`), tap-to-walk & tap-to-pet GPU picking, `Orbit` / `1P POV` (hands) / `3P` (gray buddy) camera modes, toggleable floor reference grid, PBR Eye Atlas blinking/expressions, and day/night lighting. |
| **Filament Studio** | [`FilamentStudioViewport`](app/src/main/java/com/example/pet_gloopie/render/FilamentStudioViewport.kt) | Filament `ModelViewer` + `filamat-android` (`MaterialBuilder`) | PBR Native animation inspector: 35-clip playback/scrubbing/speed/crossfade blending, chained combos (`Sleep Cycle`, `InkJet Skill`, `Hop & Land`, `Aqua Cast`, `Pick & Walk`), `Flow->Idle` toggle, floor grid, and 2x4 Eye Atlas expression tester (`Normal`, `Happy`, `Calm`, `Focused`, `Sleepy`, `Teary`, `Wink`, `Dizzy`). |
| **SceneView DSL** | [`SceneViewViewport`](app/src/main/java/com/example/pet_gloopie/render/SceneViewViewport.kt) | `io.github.sceneview:sceneview:4.79.0` | Evaluating declarative Jetpack Compose `SceneView { ModelNode(...) DynamicSkyNode(...) }` ergonomics against direct Filament. |

### Shared Core Layers
- **Models & State (`model/PetModels.kt`)**: Immutable state containers for Pals, environments, animation clips, diagnostics, and pet stats.
- **Asset Pipeline (`assets/AssetCatalog.kt`)**: Automatically prioritizes real `.glb` / `.png` / `.ogg` / `.wav` files under `pals/`, `environments/custom/`, `icons_and_ui/`, `props/`, and `audio/custom/` and falls back cleanly to rigged animated placeholders, procedural PNG icons, and WAV chimes in `app/src/main/assets/placeholders/`. Also supports **on-device `.glb` imports** via the `+ .GLB` button (`OpenDocument` -> internal storage) and **bundle imports** via `python tools/import_bundle.py <bundle_dir>`.
- **Dynamic Animation Mapper (`animation/AnimationClipMapper.kt`)**: Zero hardcoded clip names. Inspects `Animator.getAnimationName(i)` at runtime, infers semantic pet states (`IDLE`, `WALK`, `HAPPY`, `EAT`, `SLEEP`, `PLAY`, `WAVE`, `SPLASH`) including Unreal/Palworld `OctopusGirl` action names, drives chained non-looping clip completion (`onClipPlaybackCompleted`), and persists per-Pal manual clip overrides via DataStore.
- **Audio & Haptics (`audio/SoundAndHapticsManager.kt`)**: Low-latency `SoundPool` + tactile haptics for every toybox interaction, level-up, 3D tap-to-pet, and capture cue, with mute toggle persisted in DataStore.
- **Interaction Engine & Lighting (`game/PetGameEngine.kt`)**: Real-time toybox interaction feedback, XP/leveling, and clock-driven day/sunset/night lighting calculations.
- **Persistence (`data/PetPreferencesRepository.kt`)**: Jetpack DataStore Preferences (`gloopie_pet_state`).
- **Two-Pass Capture & HD MP4 Pipeline (`capture/ViewportCaptureManager.kt`, `render/OfflineVideoRenderer.kt`)**: Live `PixelCopy` PNG snapshots into `Pictures/GloopiePet`, plus full-speed `60Hz` telemetry capture followed by deterministic `30 FPS` H.264 portrait (`544x960`) MP4 rendering via headless Filament `SwapChain` + `Renderer.readPixels` -> `MediaCodec` + `MediaMuxer` (`Movies/GloopiePet`).

---

## 2. Asset Pipeline & Drop-In Instructions

### Bundled Placeholders (Working Out of the Box)
Generated via [`tools/generate_placeholder_glbs.py`](tools/generate_placeholder_glbs.py) and [`tools/generate_placeholder_media.py`](tools/generate_placeholder_media.py) into `app/src/main/assets/placeholders/`:
- `gloopie_placeholder.glb` — rigged 14-joint aquatic octopus with 7 clips (`Idle`, `Walk`, `Happy_Jump`, `Eat_Snack`, `Sleep_Curl`, `Wave_Greeting`, `Aqua_Splash`)
- `gloopie_primo_placeholder.glb` — rigged coral-gold Primo variant with 7 differently named clips (`Idle_Primo`, `Walk_Primo`, `Joy_Dance`, `Snack_Munch`, `Nap_Drift`, `Cheer_Wave`, `Bubble_Burst`) to verify dynamic clip mapping
- `env_meadow_placeholder.glb`, `env_beach_placeholder.glb`, `env_lagoon_placeholder.glb` — stylized diorama stages (`Sunny Meadow`, `Coral Cove`, `Starlight Lagoon`) grounded at `y = 0`
- `prop_berry_placeholder.glb`, `prop_ball_placeholder.glb`, `prop_cushion_placeholder.glb`, `prop_sponge_placeholder.glb` — interactive Feed/Play/Nap/Splash 3D props
- `icon_{gloopie,primo,berry,ball}_placeholder.png` & `sfx_{pet,eat,play,nap,wave,splash,levelup}.wav` — cute aquatic PNG badge icons and procedural chime SFX

### Dropping In Real Palworld Assets (Untracked by `.gitignore`)
1. Export Gloopie (`OctopusGirl`) and Gloopie Primo from Blender as binary **`.glb`** (`+Y up`, include armature/skinning, export all actions, include shape keys if present).
2. Drop files manually (or run `python tools/import_bundle.py <path_to_gloopie_export_bundle>`):
   - `app/src/main/assets/pals/gloopie/gloopie.glb` & `icon.png`
   - `app/src/main/assets/pals/gloopie_primo/gloopie_primo.glb` & `icon.png`
   - `app/src/main/assets/environments/custom/{meadow,beach,lagoon}.glb` *(optional dioramas)*
   - `app/src/main/assets/icons_and_ui/{berry,ball}.png` & `props/{berry,ball,cushion,sponge}.glb`
   - `app/src/main/assets/audio/custom/{pet,eat,play,nap,wave,splash,levelup}.ogg|.wav`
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
