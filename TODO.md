# Pet Gloopie — To-Do & Back-Burner List

> **Status:** All queued Pass 4 fixes are finished and removed; only unfinished art & future ideas remain below.

---

## 1. Facial Expressions, Blender & Custom Art (Back-Burner)

- [ ] **Expand `eye_atlas.png` Beyond 8 Expressions**
  - Current `eye_atlas.png` (`1024x1024`, `2x4` grid of `512x256` cells) has all 8 slots full (`Normal`, `Happy`, `Bored`, `Fierce`, `Sleepy`, `Teary`, `Wink`, `Dizzy`).
  - To add new faces: expand to `2048x2048` (`4x4` = 16 slots) or `1024x2048` (`2x8` = 16 slots), update UV scaling in `FilamentShaderLibrary.buildEyeAtlasMaterial()`, add enum entries to `PalEyeExpression` (`PetModels.kt`), and set `shouldShowBrows` per expression.

- [ ] **Mouth & Face Variety via Blender**
  - Use Gloopie's rigged `mouth` + `teethA..D` bones or add **Shape Keys (Morph Targets)** in Blender exported in `.glb` (already supported via `FilamentLightingHelper.applyMorphWeights` and `PoseAndGlbParser`).
  - Keep custom Blender poses & animations cleanly separated under `app/src/main/assets/custom/poses/` and `app/src/main/assets/custom/animations/`.

- [ ] **Custom Texture / Variant Edits in Blender**
  - Preserve `MI_OctopusGirl_Eye`, `MI_OctopusGirl_Brow`, and `MI_OctopusGirl_Body` material names and standard glTF PBR maps (`_B`, `_N_gl`, `_M_orm`, `_EM`) when exporting `.glb`.

---

## 2. Future Architecture & Feature Ideas (Back-Burner)

- [ ] **Custom Environment Dioramas**
  - Replace or supplement placeholder stages (`env_meadow_placeholder.glb`, `env_beach_placeholder.glb`, `env_lagoon_placeholder.glb`) under `app/src/main/assets/environments/custom/`.

- [ ] **Richer Pet Personality & AI**
  - Time-of-day routines (sleepier at night, playful in morning), favorite toy affinities, and deeper 1P/3P visitor reactions.

- [ ] **Studio & Capture Polish**
  - Saved Studio camera/lighting presets and additional pose/curl presets.

- [ ] **Prototype Pruning & APK Slimming (when ready)**
  - Remove `SceneView DSL` (`SceneViewViewport.kt` + `io.github.sceneview:sceneview`) if keeping Direct Filament (`Pet World` + `Filament Studio`).
  - Pre-compile `.mat` shaders offline with `matc` so `filamat-android` can be dropped to reduce APK size.
