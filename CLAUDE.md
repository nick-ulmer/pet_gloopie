# Gloopie Pet App — Project Context

This file gives a Claude Code instance the full context for this project: goals, decisions made so far, the asset pipeline, verified technical facts, open questions, and how the owner (Nick) wants to work. Read all of it before proposing anything.

---

## 1. Working rules (owner preferences — follow these strictly)

1. **Never write code without permission.** Present thoughts and a design first and wait for explicit approval, even when a feature has been requested.
2. **Never do anything that was not directly asked for.** No unrequested features, files, tests, refactors, or "while I was in there" changes.
3. **Code comments must be very verbose and explanatory.** Explain what each section does and why, including Godot-specific concepts (nodes, signals, resources, import behavior).
4. **When delivering code updates, provide only the changed files**, not the whole project.
5. **Ask before using a large amount of effort/tokens**, creating a large document, or building any implementation.
6. Communication style: plain, direct, analytical. No filler, no validation phrases, no cautionary commentary. State uncertainty plainly.
7. If the owner asks for a short answer, answer the question and stop.

---

## 2. Goals

### Long-term goal
A personal-use interactive virtual-pet app featuring **Gloopie** and **Gloopie Primo** (Pals from the game *Palworld*), built from the game's own extracted assets (models, skeletons, animations, textures, icons). Personal use only, not distributed.

### Current milestone (Milestone 1): Viewer
A mobile (Android) app that:
- Loads and displays Gloopie and Gloopie Primo 3D models.
- Plays their native animations, selectable from a UI.
- Places them in one or two small, simple scenic environments. **Not the Palworld map**, just nice-looking scenery.
- Uses **basic shaders**: Godot's built-in StandardMaterial3D and/or a simple toon shader. No attempt at an exact recreation of Palworld's materials.
- Has touch camera controls (orbit, zoom).

### Later milestones (not in scope until the owner says so)
- Pet mechanics: stats (hunger, mood, energy), interactions (tap, feed, play), animation state machine driven by pet state, day/night behavior.
- Icons and UI using extracted game icons.

### Explicit non-goals
- No HarmonyOS support (owner said to disregard it).
- No Kotlin/SceneView build (Godot was chosen; see §4).
- No Palworld world/map extraction.
- No distribution, store publishing, or public hosting of game assets.

---

## 3. Owner context

- Experienced in automation, Python, web apps, and the Microsoft ecosystem. New to Godot and to game-asset pipelines, so explain Godot concepts when they first come up.
- Has a Rocky Linux Docker server with Cloudflare Tunnel. Not relevant to Milestone 1.
- Already has Palworld game files extracted, believed to be from **FModel**, including both Gloopie and Gloopie Primo (so the extraction is from Palworld 1.0 or later).
- **Unknown, check first:** the exact format of the existing exports (.uemodel/.ueanim, .psk/.psa, .gltf/.glb, or raw .uasset). This decides the Blender import step. Ask the owner or inspect the folder before planning the import.

---

## 4. Decisions made

| Decision | Choice | Reason |
|---|---|---|
| Engine | **Godot 4.6.x (standard build, GDScript)** | Free (MIT), first-class glTF and skeletal animation import, custom shaders, Android export, and it grows into a full pet game. |
| Language | **GDScript** | C# Android export is still experimental in Godot 4.x. |
| Target platform | **Android** | Owner's phone. |
| Renderer | **Mobile renderer** | Designed for phones. Note that some features (e.g. automatic mesh LOD/HLOD visibility ranges) are documented as Forward+ only. |
| Model interchange format | **glTF binary (.glb)**, one file per Pal containing mesh + skeleton + all animations | Native Godot import path; keeps the original game data with only the container converted. |
| Conversion tool | **Blender** with the UEFormat or PSK/PSA add-on | No phone engine reads Unreal .uasset/.uemodel directly. |
| Shading | StandardMaterial3D first; optional simple toon shader | The owner asked for basic shaders. Unreal material graphs do not export. |
| Environments | Free CC0 asset packs, not Palworld maps | Owner requirement. Also keeps phone performance manageable. |
| Rejected alternative | Kotlin + SceneView (Filament) | Good glTF viewer, but weak for growing into a game. Camera, scene, and UI would all be hand-built. |

---

## 5. Asset pipeline

```
Palworld install
   │  FModel (UE5.1 profile + .usmap mappings)
   ▼
Exported files: .uemodel/.ueanim (preferred) or .psk/.psa, textures (.png), material property .json
   │  Blender + UEFormat add-on (or PSK/PSA add-on)
   ▼
One armature + mesh per Pal, all animations attached as Actions
   │  Blender glTF 2.0 export (.glb, include all actions, include skinning, morph targets if present)
   ▼
res://assets/pals/<pal>/<pal>.glb
   │  Godot import (Advanced Import Settings + import script for looping)
   ▼
Scene with AnimationPlayer containing all clips
```

### 5.1 FModel facts (verified)
- Palworld 1.0 still runs on the **Unreal Engine 5.1** branch. FModel game profile: **GAME_UE5_1**.
- UE5 games need a **mappings file (.usmap)** for unversioned properties. It can be generated with UE4SS (Dumper tab → generate .usmap, output next to the game's shipping exe) or taken from community mapping archives. Settings → enable "Local Mapping File" → select the .usmap.
- FModel requires the **.NET 8 Desktop Runtime**.
- Preferred mesh export format: **UEFormat (.uemodel / .ueanim)**. Settings → Models tab → Mesh Format = UEFormat. The community considers it more accurate than PSK/PSA or glTF, and it carries LODs, normals, UVs, vertex colors, materials, weights, bones, sockets, and morph targets.
- FModel's glTF export had a fix in a recent release. Older builds may produce bad glTF, so prefer UEFormat.
- Material info: right-click material assets → save properties as **.json**. This tells you which texture belongs to which material slot. FModel's export folder layout is inconsistent (sometimes `Game/…`, sometimes `<GameName>/Content/…`), so expect some manual relinking.
- Gloopie's internal asset name is **`OctopusGirl`** (its icon file is `T_OctopusGirl_icon_normal`). Search packages for `OctopusGirl` to find the mesh, animations, textures, and icon. **Gloopie Primo's internal name is unverified**; it is likely a variant of the same name, so search for it.
- Not verified: whether Palworld's .pak files require an AES key. The owner's existing extraction already works, so it is not a blocker.

### 5.2 Blender facts
- **UEFormat add-on:** github.com/h4lfheart/UEFormat (also referenced as halfuwu/UEFormat). Imports .uemodel and .ueanim.
- **PSK/PSA add-on:** DarklightGames `io_scene_psk_psa`, available as a Blender extension. Use it if the exports are .psk/.psa.
- Animations share the Pal's skeleton, so they apply directly to the imported armature with no retargeting.
- Export settings to use: glTF Binary (.glb); include Armature/Skinning; Animation mode that exports **all actions** (each action becomes a named glTF animation); include Shape Keys if the mesh has morph targets.
- Possible scale or axis mismatch between Unreal (cm, Z-up) and Godot (m, Y-up). Verify scale after the first import.

### 5.3 Godot import facts
- A .glb with multiple animations imports into a single **AnimationPlayer** with all clips. To exclude clips, delete them in Blender before export.
- **Looping gotcha:** a glTF clip with no loop setting imports as non-looping (one report on Godot 4.5.1: it plays once and stops). Set loop mode per clip in Advanced Import Settings (double-click the .glb), or use an **import script** that sets loop mode for idle/walk/sleep clips on every reimport. The plan is to use an import script so the setting survives reimports.
- Advanced Import Settings also controls embedded texture handling (extract, embed, or discard) and allows per-material overrides.
- Performance note from Godot docs: skinning and morphing are expensive on mobile. Lower polygon counts or limit how many animated models are on screen. Milestone 1 has one or two Pals on screen, which should be fine.

---

## 6. Godot / Android setup (verified requirements)

1. Install **Godot 4.6.x standard** (latest patch) and its **export templates** (Editor → Manage Export Templates).
2. Install **OpenJDK 17**. Newer JDKs work, but Godot recommends 17.
3. Install the **Android SDK** (Android Studio is easiest) with:
   - Android SDK Platform-Tools 35.0.0 or later
   - Android SDK Build-Tools 35.0.1
   - Android SDK Platform 35
   - Android SDK Command-line Tools (latest)
   - On Linux, do not use a distro-packaged SDK; Godot's docs say these are often outdated.
4. Godot → Editor Settings → Export → Android: set **Java SDK Path** and **Android SDK Path**.
5. Project → Export → add an **Android** preset. A debug keystore is used for debug builds. Enable **Runnable** for one-click deploy.
6. On the phone: enable Developer Options → USB debugging. Connect it and use the one-click deploy button in the editor.
7. Renderer: set the project to the **Mobile** rendering method.

---

## 7. Claude Code tooling

- **Godot MCP server** (Coding-Solo/godot-mcp). Lets Claude launch the editor, run the project in debug mode, read console output and errors, and stop the project.
  - Install: `claude mcp add godot -- npx @coding-solo/godot-mcp`
  - Optional env vars: `GODOT_PATH=/path/to/godot`, `DEBUG=true`
  - Requires Node.js 18 or newer.
  - Other MCP servers exist that run inside the editor as a plugin (live scene-tree access), but they were not evaluated.
- The owner may also use Google Antigravity (which supports Gemini and Claude models). This file applies there too.

---

## 8. Proposed project structure (design — not yet approved for implementation)

```
gloopie-pet/
├── project.godot                    # Mobile renderer, portrait or landscape TBD
├── CLAUDE.md                        # this file
├── .gitignore                       # MUST exclude assets/pals/** (game assets never committed to a public repo)
├── assets/
│   ├── pals/
│   │   ├── gloopie/                 # gloopie.glb + extracted textures (owner supplies)
│   │   └── gloopie_primo/           # gloopie_primo.glb + textures (owner supplies)
│   ├── environments/
│   │   ├── meadow/                  # built from CC0 nature kit pieces
│   │   └── beach/                   # second environment (fits Gloopie's water typing)
│   └── sky/                         # CC0 HDRI(s)
├── import/
│   └── pal_import.gd                # EditorScenePostImport script: sets loop modes on clips
├── shaders/
│   └── toon.gdshader                # optional simple stepped-lighting toon shader
├── scenes/
│   ├── main.tscn                    # root: environment + pal + camera + UI
│   ├── pals/gloopie.tscn            # inherited scene from the .glb, material overrides
│   ├── pals/gloopie_primo.tscn
│   └── environments/*.tscn
└── scripts/
    ├── orbit_camera.gd              # one-finger orbit, pinch zoom, clamped angles
    ├── viewer_ui.gd                 # Pal picker, animation list (from AnimationPlayer), environment picker
    └── pal_controller.gd            # wraps AnimationPlayer; future home of pet state machine
```

Design notes:
- The animation list in the UI should be **populated dynamically** from the AnimationPlayer's animation names, so no clip names are hardcoded. Actual Palworld clip names are unknown until import.
- Pals are instanced into `main.tscn` at runtime so switching between Gloopie and Primo is a scene swap.
- Environments are separate scenes swapped the same way.
- Material overrides live in the inherited Pal scenes, not in the .glb, so reimporting does not wipe them.

---

## 9. Environment asset sources (free, CC0)

- **Quaternius — Stylized Nature MegaKit**: 110+ nature models in a stylized, soft look (trees, bushes, flowers, rocks, grass, mushrooms). Closest stylistic match to Palworld. quaternius.com / opengameart.org
- **Kenney — Nature Kit**: trees, rocks, terrain pieces, waterfall, props. Includes glTF. kenney.nl
- **Poly Haven**: CC0 HDRIs for sky and ambient lighting, plus textures. polyhaven.com
- Keep environments small. Prefer a few dozen props plus a ground mesh. Bake or keep lighting simple (one DirectionalLight3D plus sky/ambient) for the mobile renderer.

---

## 10. Open questions / unknowns (resolve before or during implementation)

1. Format of the owner's existing exports (§3).
2. Gloopie Primo's internal asset name.
3. Animation clip names and count for each Pal. Discover these after the Blender import.
4. Whether the meshes use morph targets for facial expressions.
5. Polygon counts and texture resolutions. These decide whether decimation or texture downscaling is needed on mobile.
6. Unreal-to-Godot scale and axis correction needed after import.
7. Which texture maps exist per material (base color, normal, masks), from the material .json.
8. Portrait or landscape orientation (ask the owner).

---

## 11. Suggested order of work

1. Inspect the existing export folder; identify the format (§10.1).
2. Blender: import Gloopie, verify the skeleton and a few animations play, hook up the base color and normal textures, export `gloopie.glb`. Repeat for Primo.
3. Create the Godot project (Mobile renderer), drop in the .glb files, confirm the import and animations play in the editor.
4. Android export setup (§6); deploy a minimal scene to the phone. This proves the pipeline end to end.
5. Then, with approval for each: camera script → UI → environments → toon shader.

---

## 12. Legal / handling notes

- Game assets are Pocketpair's property. This project is personal use only.
- Never commit extracted game assets to a public repository. `.gitignore` must exclude `assets/pals/**` and any raw export folders.
- Do not publish the APK or host it publicly.
- Pocketpair publishes "Guidelines for Derivative Works" (pocketpair.jp). Review them before any sharing beyond personal devices.
