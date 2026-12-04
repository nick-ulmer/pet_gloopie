Palworld Extracted Assets Drop-In Folder (Untracked by Git)
============================================================

Place your personal Blender-exported .glb files and extracted PNG icons here:

1. Gloopie (internal Palworld name: OctopusGirl)
   - Model + Skeleton + Animations:
     app/src/main/assets/pals/gloopie/gloopie.glb
   - Optional Pal icon (from T_OctopusGirl_icon_normal):
     app/src/main/assets/pals/gloopie/icon.png

2. Gloopie Primo
   - Model + Skeleton + Animations:
     app/src/main/assets/pals/gloopie_primo/gloopie_primo.glb
   - Optional Pal icon:
     app/src/main/assets/pals/gloopie_primo/icon.png

3. Optional Custom CC0 Environment Dioramas (Meadow / Beach / Custom)
   - app/src/main/assets/environments/custom/meadow.glb
   - app/src/main/assets/environments/custom/beach.glb

Notes:
- The app automatically prefers real files in assets/pals/ when present and falls back
  to the rigged, animated placeholders in assets/placeholders/ when missing.
- You can ALSO test any .glb straight from your phone storage (Downloads, Drive, etc.)
  at runtime using the in-app "Import .GLB" button without rebuilding the APK.
- All files under assets/pals/** and environments/custom/** are ignored by .gitignore.
