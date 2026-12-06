# Custom Poses (User-Created & Blender Exports)

This folder is **separate from extracted Palworld game-native assets** (`assets/pals/`, `assets/props/`).

## Adding Blender Poses
1. Keep the Palworld skeleton bone names matching `gloopie.glb` (e.g. `pelvis`, `spine_01`, `spine_02`, `neck`, `head`, `upperarm_l`, `lowerarm_l`, `hand_l`, `upperarm_r`, `lowerarm_r`, `hand_r`, `ear_01_l`, `ear_01_r`, `legA_01..08`, `legB_01..08_l/r`, `legC_01..08_l/r`, `legD_01..08`).
2. Pose Gloopie on **Frame 1** (either in the rest pose or as a 1-frame NLA/Action) with `+Y Up` and scale applied (`1.0`).
3. Export as binary **`.glb`** (armature-only is recommended so the file is tiny and works on both Gloopie and Gloopie Primo!).
4. Drop `.glb` (or saved `.json` pose files) here to bundle them into APK builds under **Custom -> Poses**, or import directly on your phone via **Pose & Curl -> Import Custom Pose (.glb)**.
