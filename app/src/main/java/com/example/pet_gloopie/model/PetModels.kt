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
    SPLASH("Pool / Bath", false),
    ATTACK("Fierce / Skill", false),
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
    CALM("Bored", 0.0f, 0.25f),
    FIERCE("Fierce", 0.5f, 0.25f),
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
    INKJET("InkJet", PetActionState.ATTACK, null, AnimationSequencePreset.INKJET_COMBO),
    JUMP("Hop!", PetActionState.PLAY, null, AnimationSequencePreset.JUMP_HOP),
    BONK("Bonk", PetActionState.ATTACK, null),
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
    val isCustomClip: Boolean = false,
    val customClipId: String? = null,
)

/**
 * Distinguishes extracted Palworld native files from user/Blender custom assets.
 */
enum class PoseSourceCategory(val label: String) {
    BUILTIN_PRESET("Preset"),
    CUSTOM_IN_APP("In-App Pose"),
    CUSTOM_BLENDER("Blender .GLB"),
}

enum class PoseBoneGroup(val label: String, val boneNames: List<String>) {
    HEAD_NECK("Head", listOf("head", "neck")),
    TORSO("Body", listOf("pelvis", "spine_01", "spine_02")),
    ARM_LEFT("L Arm", listOf("upperarm_l", "lowerarm_l", "hand_l", "finger_l")),
    ARM_RIGHT("R Arm", listOf("upperarm_r", "lowerarm_r", "hand_r", "finger_r")),
    EARS("Ears", listOf("ear_01_l", "ear_02_l", "ear_01_r", "ear_02_r")),
    HAIR("Hair", listOf("hairA_01_l", "hairA_02_l", "hairA_03_l", "hairA_01_r", "hairA_02_r", "hairA_03_r", "hairB_01", "hairB_02", "hairB_03")),
    TENTACLE_A("Tent A", (1..8).map { "legA_0$it" }),
    TENTACLE_B_L("Tent B-L", (1..8).map { "legB_0${it}_l" }),
    TENTACLE_B_R("Tent B-R", (1..8).map { "legB_0${it}_r" }),
    TENTACLE_C_L("Tent C-L", (1..8).map { "legC_0${it}_l" }),
    TENTACLE_C_R("Tent C-R", (1..8).map { "legC_0${it}_r" }),
    TENTACLE_D("Tent D", (1..8).map { "legD_0$it" }),
    SINGLE_BONE("Joint", emptyList()),
}

enum class TentacleCurlPreset(val label: String) {
    RESET("Neutral"),
    RELAXED_SPLAY("Splay"),
    CURLY_SWIRL("Swirl"),
    TIPPY_TOE("Tiptoe"),
    SWIM_FLUTTER("Swim"),
    CUDDLE_CURL("Cuddle"),
    STARFISH("Starfish"),
}

/**
 * Saved static pose (in-app posed OR imported from `custom/poses/` `.glb` files).
 */
data class CustomPoseEntry(
    val id: String,
    val name: String,
    val category: PoseSourceCategory,
    val boneRotationsDeg: Map<String, FloatArray>,
    val eyeExpression: PalEyeExpression? = null,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)

/**
 * Parsed custom animation clip retargeted from `custom/animations/` `.glb` files (separate from native clips).
 */
data class CustomAnimationEntry(
    val id: String,
    val name: String,
    val durationSeconds: Float,
    val boneCount: Int,
    val assetPath: String? = null,
    val localFilePath: String? = null,
)

enum class CaptureResolutionPreset(
    val label: String,
    val baseShortEdgePx: Int,
    val subtitle: String,
) {
    HD_720("720p", 720, "Fast HD"),
    FHD_1080("1080p", 1088, "Full HD"),
    QHD_1440("2K", 1440, "Crisp 1440p"),
    UHD_2160("4K", 2160, "Max 2160p"),
}

enum class FramingAspectPreset(
    val label: String,
    val aspectRatio: Float?, // width / height; null = full viewport
) {
    FULL_SCREEN("Full", null),
    PORTRAIT_9_16("9:16", 9f / 16f),
    SOCIAL_4_5("4:5", 4f / 5f),
    SQUARE_1_1("1:1", 1f),
    LANDSCAPE_16_9("16:9", 16f / 9f),
}

data class CaptureSettings(
    val showFramingRect: Boolean = false,
    val adjustFramingRect: Boolean = false,
    val aspectPreset: FramingAspectPreset = FramingAspectPreset.FULL_SCREEN,
    val frameCenterX: Float = 0.5f,
    val frameCenterY: Float = 0.36f,
    val frameScale: Float = 0.84f,
    val resolutionPreset: CaptureResolutionPreset = CaptureResolutionPreset.FHD_1080,
    val transparentBackground: Boolean = false,
    val highQualityRender: Boolean = true,
    val studioRimLight: Boolean = true,
    val depthOfFieldEnabled: Boolean = false,
)

enum class AutonomousAiActivity(val label: String) {
    IDLE_OBSERVE("Observing"),
    ROAMING("Exploring"),
    APPROACHING_PLAYER("Approaching You"),
    GOING_TO_STATION("Walking to Landmark"),
    BATHING("Bathing"),
    SLEEPING("Napping"),
    PLAYING("Playing"),
    SNACKING("Snacking"),
}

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
    val poseModeEnabled: Boolean = false,
    val poseDragToRotate: Boolean = true,
    val selectedBoneGroup: PoseBoneGroup = PoseBoneGroup.HEAD_NECK,
    val selectedSingleBoneName: String = "head",
    val boneRotationsDeg: Map<String, FloatArray> = emptyMap(),
    val activeCustomAnimationId: String? = null,
    val activePoseId: String? = null,
)

/**
 * Lightweight 60Hz scene state keyframe recorded during live play with zero GPU readback cost,
 * used by the second-pass offline Filament renderer to output smooth constant-FPS MP4/WebP.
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
    val poseFreezeFrame: Boolean = false,
    val boneRotationsDeg: Map<String, FloatArray> = emptyMap(),
)

/** Timestamped SFX cue recorded during Pass 1 so Pass 2 mixes matching audio. */
data class RecordedAudioCue(
    val timeSec: Float,
    val assetPath: String,
)

/** Normalized viewport capture box (`0..1` left..right, top..bottom). */
data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val widthFrac: Float get() = (right - left).coerceAtLeast(0.05f)
    val heightFrac: Float get() = (bottom - top).coerceAtLeast(0.05f)
}

/** Full timeline captured during Pass 1 video recording for deterministic Pass 2 render. */
data class RecordedTimeline(
    val pal: PalAssetOption,
    val environment: EnvironmentOption?,
    val timeOfDayMode: TimeOfDayMode,
    val durationSec: Float,
    val samples: List<RecordedFrameSample>,
    val audioCues: List<RecordedAudioCue> = emptyList(),
    val showGrid: Boolean = false,
    val captureSettings: CaptureSettings = CaptureSettings(),
    val viewportWidthPx: Int = 1080,
    val viewportHeightPx: Int = 1920,
    val cropRect: NormalizedCropRect = NormalizedCropRect(),
)

/** Metadata for a portrait MP4/WebP video clip recorded from the 3D scene. */
data class RecordedClip(
    val id: String,
    val filePath: String,
    val fileName: String,
    val durationSec: Int,
    val timestampEpochMs: Long,
    val palName: String,
    val prototypeMode: RendererPrototypeMode,
    val isTransparentWebp: Boolean = false,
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
