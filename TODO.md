# Pet Gloopie — To-Do & Back-Burner List

> **Status:** Section 1 (Pass 4) implemented and verified on `R5CTB1DAG9V`; Sections 2–3 remain back-burner ideas.

---

## 1. Active Fixes & Polish (Next Up When Ready)

- [x] **Calm Down Movement Speed & AI Interest Switching**
  - Slow down `PAL_WALK_SPEED_MPS` in `WorldNavigationController.kt` (currently `1.65f` -> target ~`0.85f`) and soften turn rates (`360°/s` -> ~`185°/s` walk / `135°/s` idle) so Gloopie glides smoothly instead of zipping and snapping.
  - Lengthen `scheduleNextAutoRoam` & `transitionToIdleCleanly()` idle dwell in `PetViewModel.kt` (currently `4.2-7.8s` -> target `15-26s` of relaxed Idle), extend autonomous sleep duration (`12s` -> `26-36s`), and reduce unnecessary station-hopping when stats are already healthy.
  - Slightly slow `WALK` playback speed (~`0.88x`) and soften `applyCrossFade` / head look-at lerp rates in `PetWorldFilamentViewport.kt`.

- [x] **Fix Double-Looking Eyelashes (`MI_OctopusGirl_Brow` `TEXCOORD_1` / `UV1` Per-Expression Masking)**
  - **Root Cause Confirmed in `gloopie.glb` / `gloopie_primo.glb`:** `MI_OctopusGirl_Brow` (`4,096` tris) stores **8 copies of 512 tris each**, tagged in **`TEXCOORD_1` (`UV1`)** to the `2x4` eye-atlas grid (`512` tris per slot):
    - `Normal` `(0, 0)`, `Bored` `(0, 0.25)`, `Fierce` `(0.5, 0.25)`, `Teary` `(0.5, 0.50)` use the snug outer lower-lash set (**Option A**).
    - `Sleepy` `(0, 0.50)` uses a slightly lowered set (**Option B**) hugging the closed sleep lid.
    - `Happy`, `Wink`, and `Dizzy` tuck their copies inside/behind the head mesh so no lashes show.
  - Because our Filament shader currently renders the whole `MI_OctopusGirl_Brow` primitive whenever `shouldShowBrows == true`, all 4 Option A copies + `Sleepy`'s Option B copy render stacked together ("2 sets in one place").
  - **Proper Fix (`FilamentShaderLibrary.kt`):** Replace the opaque `MI_OctopusGirl_Brow` material instance with a custom Filament shader (`require(VertexAttribute.UV1)`) driven by the same `(uOffset, vOffset)` sent to the eye atlas, discarding/masking fragments outside the active `[uOffset..uOffset+0.5, vOffset..vOffset+0.25]` `UV1` cell (no `.glb` edits required; keeps `Option A` on open/bored/fierce/teary, `Option B` on `Sleepy`, and auto-hides on `Happy/Wink/Dizzy`). Also verify lash tone (`#000000` black vs dark gray under lit shading) matches the eye outline cleanly.

- [x] **Prevent Bottom HUD Pill Overlap**
  - Keep `nearbyHint` (`"Give Bath Sponge to Gloopie"`) and transient `statusToastMessage` (`"Autonomous AI Paused"`) from stacking on top of each other in `Pet World`.

- [x] **Export Directly to `DCIM/GloopiePet/` (`PNG/`, `MP4/`, `WebP/`, `Debug/`) & Remove App-Internal Viewer/Copies**
  - **Unified DCIM Folder (`ViewportCaptureManager.kt`):** Route all public MediaStore exports directly into:
    - `DCIM/GloopiePet/PNG/` (snapshots `.png`)
    - `DCIM/GloopiePet/MP4/` (offline 30 FPS videos `.mp4`)
    - `DCIM/GloopiePet/WebP/` (transparent animated `.webp`)
    - `DCIM/GloopiePet/Debug/` (any automated device-test captures instead of `/sdcard/` root)
  - **No App-Internal Duplicates:** Stop saving permanent copies into `context.filesDir/captures` and `context.filesDir/recordings` (use temporary `cacheDir` during offline render if needed, then delete immediately after exporting to `DCIM/GloopiePet/`).
  - **Purge Legacy App-Private Files + One-Time Migration:** When updating the app, purge old duplicate files inside `context.filesDir/captures` & `context.filesDir/recordings`, and do a one-time move of previously exported files (`Pictures/GloopiePet/`, `Movies/GloopiePet/`) into `DCIM/GloopiePet/{PNG,MP4,WebP}/` (plus move leftover test screenshots from `/sdcard/` root into `DCIM/GloopiePet/Debug/`).
  - **Remove In-App Media Viewer (`GloopieSheets.kt`, `GloopieApp.kt`, `PetViewModel.kt`):** Keep Capture/Quality/Aspect/Alpha settings accessible, remove `"Saved Portrait Videos"` and `"Saved Snapshots"` lists (`snapshots` / `recordedClips` state), and replace the gallery count badge in the top bar with a clean Capture Settings button.

---

## 2. Facial Expressions, Blender & Custom Art (Back-Burner)

- [ ] **Expand `eye_atlas.png` Beyond 8 Expressions**
  - Current `eye_atlas.png` (`1024x1024`, `2x4` grid of `512x256` cells) has all 8 slots full (`Normal`, `Happy`, `Bored`, `Fierce`, `Sleepy`, `Teary`, `Wink`, `Dizzy`).
  - To add new faces: expand to `2048x2048` (`4x4` = 16 slots) or `1024x2048` (`2x8` = 16 slots), update UV scaling in `FilamentShaderLibrary.buildEyeAtlasMaterial()`, add enum entries to `PalEyeExpression` (`PetModels.kt`), and set `shouldShowBrows` per expression.

- [ ] **Mouth & Face Variety via Blender**
  - Use Gloopie's rigged `mouth` + `teethA..D` bones or add **Shape Keys (Morph Targets)** in Blender exported in `.glb` (already supported via `FilamentLightingHelper.applyMorphWeights` and `PoseAndGlbParser`).
  - Keep custom Blender poses & animations cleanly separated under `app/src/main/assets/custom/poses/` and `app/src/main/assets/custom/animations/`.

- [ ] **Custom Texture / Variant Edits in Blender**
  - Preserve `MI_OctopusGirl_Eye`, `MI_OctopusGirl_Brow`, and `MI_OctopusGirl_Body` material names and standard glTF PBR maps (`_B`, `_N_gl`, `_M_orm`, `_EM`) when exporting `.glb`.

---

## 3. Future Architecture & Feature Ideas (Back-Burner)

- [ ] **Custom Environment Dioramas**
  - Replace or supplement placeholder stages (`env_meadow_placeholder.glb`, `env_beach_placeholder.glb`, `env_lagoon_placeholder.glb`) under `app/src/main/assets/environments/custom/`.

- [ ] **Richer Pet Personality & AI**
  - Time-of-day routines (sleepier at night, playful in morning), favorite toy affinities, and deeper 1P/3P visitor reactions.

- [ ] **Studio & Capture Polish**
  - Saved Studio camera/lighting presets and additional pose/curl presets.

- [ ] **Prototype Pruning & APK Slimming (when ready)**
  - Remove `SceneView DSL` (`SceneViewViewport.kt` + `io.github.sceneview:sceneview`) if keeping Direct Filament (`Pet World` + `Filament Studio`).
  - Pre-compile `.mat` shaders offline with `matc` so `filamat-android` can be dropped to reduce APK size.
