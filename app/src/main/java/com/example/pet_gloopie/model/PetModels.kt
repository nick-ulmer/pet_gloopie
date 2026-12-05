package com.example.pet_gloopie.model

/**
 * Core domain models, enums, and immutable UI state containers for the Gloopie Pet App.
 *
 * Design philosophy (matching the prototype-exploration phase):
 * - Everything uses clean immutable data classes so Jetpack Compose UI state updates
 *   predictably without hidden mutation bugs.
 * - Nothing hardcodes Palworld-specific animation clip names; instead, [PetActionState]
 *   represents semantic behaviors that [com.example.pet_gloopie.animation.AnimationClipMapper]
 *   matches dynamically against whatever skeletal animations a `.glb` provides.
 */

/**
 * Identifies the three selectable 3D rendering / architecture prototypes built into this app.
 *
 * Having all three side by side lets us test trade-offs directly on a physical Android phone
 * before deciding which branch to keep and which to prune:
 * 1. [PET_WORLD]: Multi-asset Filament diorama combining Pal + Scenic Environment + 3D Props
 *    + touch care loop + dynamic day/night lighting.
 * 2. [FILAMENT_STUDIO]: Direct Google Filament `ModelViewer` inspector with runtime
 *    `MaterialBuilder` custom shader overrides (Toon/Rim/Holo), timeline scrubbing, crossfading,
 *    and deep mesh/skeleton diagnostics.
 * 3. [SCENEVIEW_COMPOSE]: Declarative Jetpack Compose wrapper (`io.github.sceneview:sceneview`)
 *    demonstrating Compose-native 3D node management for comparison against direct Filament.
 */
enum class RendererPrototypeMode(
    val title: String,
    val shortBadge: String,
    val description: String,
) {
    PET_WORLD(
        title = "Pet World",
        shortBadge = "World",
        description = "Multi-asset Filament diorama + care stats + interactive props",
    ),
    FILAMENT_STUDIO(
        title = "Filament Studio",
        shortBadge = "Studio",
        description = "Direct Filament gltfio viewer + runtime shaders + clip inspector",
    ),
    SCENEVIEW_COMPOSE(
        title = "SceneView DSL",
        shortBadge = "SceneView",
        description = "Declarative Compose SceneView 4.x prototype for side-by-side comparison",
    ),
}

/**
 * Shading / material overrides available in the direct Filament prototypes.
 *
 * - [PBR_NATIVE]: Renders the `.glb` with its original glTF physically-based materials unmodified.
 * - [TOON_CEL]: Replaces surface materials at runtime using `filamat-android`'s `MaterialBuilder`
 *   to quantize lighting into crisp anime/Palworld-inspired cel-shaded bands (vertex colors
 *   or tinted palette preserved via parameters).
 * - [COZY_RIM_GLOW]: Soft lit look with warm studio rim/accent tint.
 * - [AQUA_HOLO]: Translucent-style stylized cyan/magenta sci-fi debug shader for inspecting
 *   mesh silhouettes and normals.
 */
enum class ShaderVisualMode(
    val label: String,
    val subtitle: String,
) {
    PBR_NATIVE("PBR Native", "Original glTF materials & textures"),
    TOON_CEL("Toon Cel", "Stepped anime lighting via runtime MaterialBuilder"),
    COZY_RIM_GLOW("Warm Rim", "Soft cozy rim highlight tint"),
    AQUA_HOLO("Aqua Holo", "Stylized silhouette & fresnel inspection look"),
}

/**
 * Lighting & time-of-day presets controlling directional sun elevation, sky gradient,
 * and indirect ambient light intensity.
 */
enum class TimeOfDayMode(
    val label: String,
) {
    AUTO_SYSTEM("Auto (Clock)"),
    MORNING("Morning"),
    AFTERNOON("Daylight"),
    GOLDEN_HOUR("Sunset"),
    STARLIGHT_NIGHT("Night"),
}

/**
 * Semantic pet actions / animation categories.
 *
 * These are intentionally decoupled from exact `.glb` animation names because Palworld
 * export clip names (e.g., `AS_OctopusGirl_Idle`, `Idle`, `Idle_Primo`) vary by model
 * and Blender export conventions.
 */
enum class PetActionState(
    val label: String,
    val shouldLoopInGame: Boolean,
) {
    IDLE("Idle", true),
    WALK("Walk / Roam", true),
    HAPPY("Happy / Joy", false),
    EAT("Eat / Munch", false),
    SLEEP("Sleep / Rest", true),
    PLAY("Play / Dance", false),
    WAVE("Wave / Greet", false),
    SPLASH("Aqua Splash", false),
    PICKED_UP("Picked Up", true),
}

/**
 * Eye expressions available on Palworld's 2x4 sprite sheet (`T_OctopusGirl_Eye_B.png`).
 */
enum class PalEyeExpression(
    val label: String,
    val uOffset: Float,
    val vOffset: Float,
) {
    AUTO("Auto", 0.0f, 0.0f),
    NORMAL("Normal", 0.0f, 0.0f),
    HAPPY("Happy", 0.5f, 0.0f),
    CALM("Calm", 0.0f, 0.25f),
    FIERCE("Focused", 0.5f, 0.25f),
    SLEEPY("Sleepy", 0.0f, 0.50f),
    TEARY("Teary", 0.5f, 0.50f),
    WINK("Wink", 0.0f, 0.75f),
    DIZZY("Dizzy", 0.5f, 0.75f),
}

/**
 * Camera / player presence mode inside Pet World.
 */
enum class CameraNavMode(
    val label: String,
    val shortBadge: String,
) {
    ORBIT("Orbit & Pan Camera", "Orbit"),
    FIRST_PERSON("First-Person Hands", "1P"),
    THIRD_PERSON("Gray Buddy Avatar", "3P"),
}

/**
 * Multi-stage skeletal animation chains automatically resolved against loaded glTF clips.
 */
enum class AnimationSequencePreset(
    val label: String,
    val clipSuffixChain: List<String>,
) {
    SLEEP_CYCLE("Sleep Cycle", listOf("SleepStart", "SleepLoop", "SleepEnd")),
    INKJET_COMBO("InkJet Skill", listOf("InkJet_Start", "InkJet_Loop", "InkJet_End")),
    JUMP_HOP("Hop & Land", listOf("JumpStart", "JumpLoop", "JumpEnd")),
    AQUA_CAST("Aqua Cast", listOf("FarSkill_Start", "FarSkill_Action", "FarSkill_End")),
    CARRY_WALK("Pick & Walk", listOf("Carrying_Start", "Carrying", "Transport")),
}

/**
 * Interactive world hotspot inside the explorable island dioramas.
 */
data class WorldStation(
    val id: String,
    val label: String,
    val worldX: Float,
    val worldZ: Float,
    val interaction: PetInteraction,
)

/**
 * High-level interactive actions & toys the user can trigger in Pet World mode.
 */
enum class PetInteraction(
    val label: String,
    val targetActionState: PetActionState,
    val propAssetPath: String? = null,
    val sequencePreset: AnimationSequencePreset? = null,
) {
    PET("Pet", PetActionState.HAPPY, null),
    FEED("Berry", PetActionState.EAT, "placeholders/prop_berry_placeholder.glb"),
    CAKE("Bread", PetActionState.EAT, "props/cake_set.glb"),
    PLAY("Sphere", PetActionState.PLAY, "placeholders/prop_ball_placeholder.glb"),
    NAP("Cushion", PetActionState.SLEEP, "placeholders/prop_cushion_placeholder.glb", AnimationSequencePreset.SLEEP_CYCLE),
    BED("Straw Bed", PetActionState.SLEEP, "props/pal_bed_primitive.glb", AnimationSequencePreset.SLEEP_CYCLE),
    WAVE("Wave", PetActionState.WAVE, null),
    SPLASH("Pool", PetActionState.SPLASH, "placeholders/prop_sponge_placeholder.glb"),
    PICK_UP("Pick Up", PetActionState.PICKED_UP, null),
    INKJET("InkJet", PetActionState.SPLASH, null, AnimationSequencePreset.INKJET_COMBO),
    JUMP("Hop!", PetActionState.PLAY, null, AnimationSequencePreset.JUMP_HOP),
    BONK("Bonk", PetActionState.HAPPY, null),
}

/**
 * Physical interactive items placed around the island that the player can pick up and carry
 * to Gloopie in 1P, 3P, or Orbit mode.
 */
enum class WorldItemKind(
    val id: String,
    val displayName: String,
    val assetPath: String,
    val interaction: PetInteraction,
    val homeX: Float,
    val homeZ: Float,
    val targetExtentM: Float,
) {
    BERRY("item_berry", "Pal Berry", "props/berry_red.glb", PetInteraction.FEED, 2.05f, -1.48f, 0.30f),
    BREAD("item_bread", "Bread", "props/cake_set.glb", PetInteraction.CAKE, 2.52f, -0.82f, 0.40f),
    SPHERE("item_sphere", "Pal Sphere", "props/pal_sphere.glb", PetInteraction.PLAY, -1.90f, 1.65f, 0.25f),
    SPONGE("item_sponge", "Bath Sponge", "placeholders/prop_sponge_placeholder.glb", PetInteraction.SPLASH, 1.02f, 2.18f, 0.28f),
}

/**
 * Describes a selectable Pal model (either real dropped-in Palworld `.glb`,
 * built-in animated placeholder `.glb`, or user-imported `.glb` from device storage).
 */
data class PalAssetOption(
    val id: String,
    val displayName: String,
    val internalCodename: String,
    val assetPath: String?,
    val localFilePath: String?,
    val iconAssetPath: String?,
    val isPlaceholder: Boolean,
    val isUserImported: Boolean,
    val accentHex: Long,
    val tagline: String,
)

/**
 * Describes a selectable 3D scenic environment diorama.
 *
 * Notice [glbAssetPath] can be null for minimal/studio void modes where we only render
 * the sky gradient and subtle ground shadow/grid instead of a heavy diorama mesh.
 */
data class EnvironmentOption(
    val id: String,
    val displayName: String,
    val glbAssetPath: String?,
    val isPlaceholder: Boolean,
    val backgroundTopHex: Long,
    val backgroundBottomHex: Long,
    val description: String,
)

/**
 * Metadata for a single skeletal animation clip discovered dynamically inside a loaded `.glb`.
 */
data class AnimationClipInfo(
    val index: Int,
    val name: String,
    val durationSeconds: Float,
    val suggestedState: PetActionState?,
    val loopByDefault: Boolean,
)

/**
 * Runtime diagnostics reported by whichever 3D renderer is currently active.
 * Useful during asset prep (checking polygon/entity counts, bone counts, morph targets,
 * bounding sizes for Unreal cm-vs-m scaling, and any load errors).
 */
data class ModelDiagnostics(
    val sourceLabel: String = "None",
    val isPlaceholder: Boolean = true,
    val entityCount: Int = 0,
    val renderableCount: Int = 0,
    val animationCount: Int = 0,
    val jointCount: Int = 0,
    val morphTargetCount: Int = 0,
    val boundingExtentMeters: Float = 0f,
    val clipNames: List<String> = emptyList(),
    val morphTargetNames: List<String> = emptyList(),
    val loadDurationMs: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * Persistent virtual-pet stats stored on-device via Jetpack DataStore.
 * All stat meters are clamped to `[0f, 100f]`.
 */
data class PetStats(
    val hunger: Float = 78f,
    val mood: Float = 84f,
    val energy: Float = 88f,
    val affection: Float = 45f,
    val cleanliness: Float = 90f,
    val xp: Int = 0,
    val level: Int = 1,
    val totalInteractions: Int = 0,
    val isSleeping: Boolean = false,
    val lastUpdatedEpochMs: Long = System.currentTimeMillis(),
)

/**
 * Playback settings used by the Viewer / Studio controls and shared across prototypes.
 */
data class PlaybackConfig(
    val selectedClipIndex: Int = 0,
    val isPlaying: Boolean = true,
    val loopEnabled: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val crossFadeDurationSec: Float = 0.28f,
    val manualNormalizedTime: Float? = null,
    val autoTurntable: Boolean = false,
    val modelYawDegrees: Float = 0f,
    val modelScaleMultiplier: Float = 1.0f,
    val morphWeights: List<Float> = emptyList(),
    val showGrid: Boolean = false,
    val autoFlowToIdle: Boolean = true,
    val eyeExpression: PalEyeExpression = PalEyeExpression.AUTO,
    val autoBlinkEnabled: Boolean = true,
)

/**
 * Lightweight 60Hz scene state keyframe recorded during live play with zero GPU readback cost,
 * used by the second-pass offline Filament renderer to output smooth constant-FPS MP4 video.
 */
data class RecordedFrameSample(
    val timeSec: Float,
    val palX: Float,
    val palY: Float,
    val palZ: Float,
    val palYawDeg: Float,
    val clipIndex: Int,
    val clipTimeSec: Float,
    val prevClipIndex: Int,
    val prevClipTimeSec: Float,
    val crossFadeAlpha: Float,
    val eyeUOffset: Float,
    val eyeVOffset: Float,
    val propAssetPath: String?,
    val propX: Float,
    val propY: Float,
    val propZ: Float,
    val propYawDeg: Float,
    val propClipTimeSec: Float,
    val cameraEye: FloatArray = floatArrayOf(0f, 1.25f, 3.3f),
    val cameraCenter: FloatArray = floatArrayOf(0f, 0.56f, 0f),
    val cameraUp: FloatArray = floatArrayOf(0f, 1f, 0f),
    val hideBrows: Boolean = false,
    val palScaleMultiplier: Float = 1.0f,
    val morphWeights: List<Float> = emptyList(),
    val rawPalMatrix: FloatArray? = null,
    val fpHandsMatrix: FloatArray? = null,
    val buddyAvatarMatrix: FloatArray? = null,
    val heldItemAssetPath: String? = null,
    val heldItemMatrix: FloatArray? = null,
    val cameraFovDeg: Double = 42.0,
)

/** Timestamped SFX cue recorded during Pass 1 so Pass 2 mixes matching audio. */
data class RecordedAudioCue(
    val timeSec: Float,
    val assetPath: String,
)

/** Full timeline captured during Pass 1 video recording for deterministic Pass 2 MP4 render. */
data class RecordedTimeline(
    val pal: PalAssetOption,
    val environment: EnvironmentOption?,
    val timeOfDayMode: TimeOfDayMode,
    val durationSec: Float,
    val samples: List<RecordedFrameSample>,
    val audioCues: List<RecordedAudioCue> = emptyList(),
    val showGrid: Boolean = false,
)

/** Metadata for a portrait MP4 video clip recorded from the live 3D surface. */
data class RecordedClip(
    val id: String,
    val filePath: String,
    val fileName: String,
    val durationSec: Int,
    val timestampEpochMs: Long,
    val palName: String,
    val prototypeMode: RendererPrototypeMode,
)

/**
 * Metadata for a captured PNG snapshot from the 3D viewport via Android's `PixelCopy`.
 */
data class CapturedSnapshot(
    val id: String,
    val filePath: String,
    val fileName: String,
    val timestampEpochMs: Long,
    val palName: String,
    val prototypeMode: RendererPrototypeMode,
)
