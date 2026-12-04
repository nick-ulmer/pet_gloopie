# Pet Gloopie — Future Ideas & Recording Roadmap

Ideas explicitly captured for later iterations once Milestone 1 assets and core loop are locked in.

---

## 1. Portrait Video Recording & Clip Sharing (Owner Request)

Target: Portrait-first (`9:16`) recording of Gloopie & Primo directly from the app on a physical Android phone.

### Implemented Today (Foundation)
- **3D Snapshot Capture (`PixelCopy`)**: [`ViewportCaptureManager`](app/src/main/java/com/example/pet_gloopie/capture/ViewportCaptureManager.kt) captures crisp ARGB PNGs directly from Filament/SceneView `SurfaceView` windows, stores an in-app gallery, and exports to `Pictures/GloopiePet` via `MediaStore`.
- **Clean View Toggle**: Top-right eye toggle hides all Compose HUD overlays for unobstructed full-screen portrait framing.

### Planned Recording Branches
1. **Clean 3D Viewport MP4 Recording (No HUD, No Permission Prompt)**
   - **How**: Spin up an offscreen `MediaCodec` / `MediaRecorder` input `Surface` (`MediaRecorder.getSurface()` or `MediaCodec.createInputSurface()`), attach a secondary Filament `SwapChain` via `engine.createSwapChain(recorderSurface)` and render the same `View` at 30/60fps into the encoder (or use `SurfaceMirrorer` in SceneView / GL blit).
   - **Pros**: Zero system "Start recording screen?" dialog; captures pure 3D Gloopie at crisp portrait resolution (e.g., `1080x1920`) even while HUD controls remain visible to the user!
2. **Full Screen + HUD + Audio Recording (`MediaProjection`)**
   - **How**: Request `MediaProjectionManager.createScreenCaptureIntent()` via `ForegroundService` (`foregroundServiceType="mediaProjection"`), piping screen + optional pet sound effects into `MediaRecorder` -> `Movies/GloopiePet/`.
   - **Pros**: Captures reactions, floating XP/mood bubbles, and care UI alongside the 3D scene.
3. **Animated Loop / Sticker / GIF Export**
   - Burst-sample `PixelCopy` frames over 1 animation cycle (e.g., `Happy_Jump` or `Wave_Greeting`) and encode into a shareable looping clip/MP4 for messaging apps.

---

## 2. Pet Game & Asset Polish Ideas

- **Extracted Palworld Icons**: Wire `app/src/main/assets/pals/gloopie/icon.png` (`T_OctopusGirl_icon_normal`) and Primo's icon into the top Pal switcher pills and care notifications.
- **Sound & Haptics**: Gentle water-droplet chimes, squishy tap haptics (`HapticFeedbackType.LongPress` / `VibrationEffect`), and cute reaction synth cues.
- **AR Desk Mode**: Toggleable AR camera backdrop (`io.github.sceneview:arsceneview`) to place Gloopie onto a real desk/floor.
- **Home Screen Companion Widget / Live Status**: Jetpack Glance widget showing Gloopie's current hunger/mood/energy and deep-linking into Feed or Play.
- **Day/Night Behavior & Mini-Events**: Autonomous sleeping curl after midnight, morning greeting wave on first launch of the day, and collectible snack props.
- **Morph Target Facial Expressions**: Once `ModelDiagnostics.morphTargetCount` confirms whether `OctopusGirl` includes blend shapes, drive blink/happy/sleepy expressions alongside skeletal animations.
