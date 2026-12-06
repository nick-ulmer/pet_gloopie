# Custom Animations (User-Created & Blender Exports)

This folder is **separate from extracted Palworld game-native clips** inside `assets/pals/gloopie/gloopie.glb`.

## Adding Blender Animations
1. Keep bone names matching Gloopie's skeleton (`root`, `pelvis`, `spine_01`, `spine_02`, `neck`, `head`, arms, hair, ears, tentacles `legA..legD`).
2. Bake or export your Action in **Blender -> glTF 2.0 (`.glb`)** with `+Y Up` and **Animation** enabled. Armature-only exports are ideal because Pet Gloopie retargets bone rotation tracks by bone name onto both Gloopie and Gloopie Primo!
3. Drop `.glb` files here to bundle them into APK builds under the **Custom Animations** category, or import them live on your phone via **Clip & Play -> Import Custom Anim (.glb)**.
