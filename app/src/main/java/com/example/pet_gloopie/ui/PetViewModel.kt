package com.example.pet_gloopie.ui

import android.app.Application
import android.net.Uri
import android.view.SurfaceView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_gloopie.animation.AnimationClipMapper
import com.example.pet_gloopie.animation.PoseAndGlbParser
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.audio.SoundAndHapticsManager
import com.example.pet_gloopie.capture.ViewportCaptureManager
import com.example.pet_gloopie.data.PersistedAppState
import com.example.pet_gloopie.data.PetPreferencesRepository
import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.AnimationClipInfo
import com.example.pet_gloopie.model.AnimationSequencePreset
import com.example.pet_gloopie.model.AutonomousAiActivity
import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.CaptureResolutionPreset
import com.example.pet_gloopie.model.CaptureSettings
import com.example.pet_gloopie.model.CapturedSnapshot
import com.example.pet_gloopie.model.CustomAnimationEntry
import com.example.pet_gloopie.model.CustomPoseEntry
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.FramingAspectPreset
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.NormalizedCropRect
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.PoseBoneGroup
import com.example.pet_gloopie.model.PoseSourceCategory
import com.example.pet_gloopie.model.RecordedAudioCue
import com.example.pet_gloopie.model.RecordedClip
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.RecordedTimeline
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TentacleCurlPreset
import com.example.pet_gloopie.model.TimeOfDayMode
import com.example.pet_gloopie.model.WorldItemKind
import com.example.pet_gloopie.model.WorldStation
import com.example.pet_gloopie.render.WorldNavigationController
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single source of truth for the entire portrait UI across all three 3D prototype engines.
 */
data class GloopieUiState(
    val pals: List<PalAssetOption> = emptyList(),
    val environments: List<EnvironmentOption> = emptyList(),
    val selectedPalId: String = "pal_gloopie",
    val selectedEnvironmentId: String = "env_meadow",
    val prototypeMode: RendererPrototypeMode = RendererPrototypeMode.PET_WORLD,
    val shaderMode: ShaderVisualMode = ShaderVisualMode.PBR_NATIVE,
    val timeOfDayMode: TimeOfDayMode = TimeOfDayMode.AUTO_SYSTEM,
    val lightingProfile: SceneLightingProfile = PetGameEngine.resolveLighting(TimeOfDayMode.AUTO_SYSTEM),
    val petStats: PetStats = PetStats(),
    val currentActionState: PetActionState = PetActionState.IDLE,
    val activePropAssetPath: String? = null,
    val reactionBanner: String? = null,
    val discoveredClips: List<AnimationClipInfo> = emptyList(),
    val clipOverridesByPal: Map<String, Map<PetActionState, String>> = emptyMap(),
    val playbackConfig: PlaybackConfig = PlaybackConfig(),
    val diagnostics: ModelDiagnostics = ModelDiagnostics(),
    val snapshots: List<CapturedSnapshot> = emptyList(),
    val recordedClips: List<RecordedClip> = emptyList(),
    val careIconsByInteraction: Map<PetInteraction, String?> = emptyMap(),
    val elementBadgePathsByPal: Map<String, List<String>> = emptyMap(),
    val soundMuted: Boolean = false,
    val isRecording: Boolean = false,
    val recordingElapsedSec: Int = 0,
    val isRenderingVideo: Boolean = false,
    val videoRenderProgress: Float = 0f,
    val cameraNavMode: CameraNavMode = CameraNavMode.ORBIT,
    val walkSpeedScale: Float = 1.0f,
    val lookSensitivityScale: Float = 1.0f,
    val heldWorldItem: WorldItemKind? = null,
    val isCarryingPal: Boolean = false,
    val nearbyHint: String? = null,
    val cameraResetNonce: Int = 0,
    val activeSequenceQueue: List<Pair<Int, Boolean>> = emptyList(),
    val statusToast: String? = null,
    val interactionLog: List<String> = emptyList(),
    val activeModalSheet: ActiveModalSheet? = null,
    val hideHudForCleanView: Boolean = false,
    val captureSettings: CaptureSettings = CaptureSettings(),
    val viewportWidthPx: Int = 1080,
    val viewportHeightPx: Int = 1920,
    val isRenderingSnapshot: Boolean = false,
    val autonomousAiEnabled: Boolean = true,
    val followVisitorEnabled: Boolean = false,
    val headLookEnabled: Boolean = true,
    val aiActivityLabel: String = AutonomousAiActivity.IDLE_OBSERVE.label,
    val customPoses: List<CustomPoseEntry> = emptyList(),
    val customAnimations: List<CustomAnimationEntry> = emptyList(),
    val activeCustomParsedAnim: PoseAndGlbParser.ParsedGlbAnimation? = null,
    val activePoseGizmoNormPos: Pair<Float, Float>? = null,
) {
    val activePal: PalAssetOption?
        get() = pals.firstOrNull { it.id == selectedPalId } ?: pals.firstOrNull()

    val activeEnvironment: EnvironmentOption?
        get() = environments.firstOrNull { it.id == selectedEnvironmentId } ?: environments.firstOrNull()

    val activeClip: AnimationClipInfo?
        get() = discoveredClips.getOrNull(playbackConfig.selectedClipIndex)
            ?: discoveredClips.firstOrNull()
}

enum class ActiveModalSheet {
    CLIP_BINDINGS,
    DIAGNOSTICS_AND_ASSETS,
    CAPTURE_AND_RECORDING,
}

/**
 * Coordinates persistent state, virtual-pet simulation ticks, dynamic animation mapping,
 * runtime `.glb` imports, and `PixelCopy` viewport snapshots.
 */
class PetViewModel(application: Application) : AndroidViewModel(application) {

    private val assetCatalog = AssetCatalog(application)
    private val preferencesRepo = PetPreferencesRepository(application)
    private val captureManager = ViewportCaptureManager(application)
    private val soundManager = SoundAndHapticsManager(application, assetCatalog)

    /** Shared camera + waypoint controller keeping 1P/3P/Gloopie world transforms across UI updates. */
    val navController = WorldNavigationController()

    private val _uiState = MutableStateFlow(GloopieUiState())
    val uiState: StateFlow<GloopieUiState> = _uiState.asStateFlow()

    /**
     * Weak/ephemeral reference to whichever 3D [SurfaceView] is currently attached, allowing the
     * top Capture button to snapshot the live hardware surface via `PixelCopy`.
     */
    private var activeSurfaceView: SurfaceView? = null
    private var activeFrameSampleProvider: (() -> RecordedFrameSample?)? = null
    private var transientReactionJob: Job? = null
    private var reactionBannerJob: Job? = null
    private var statusToastJob: Job? = null
    private var recordingTimerJob: Job? = null
    private val recordedTimelineSamples = mutableListOf<RecordedFrameSample>()
    private val recordedAudioCues = mutableListOf<RecordedAudioCue>()
    private val parsedCustomAnimCache = mutableMapOf<String, PoseAndGlbParser.ParsedGlbAnimation>()
    @Volatile
    private var latestRecordSampleTimeSec = 0f
    private var isCapturingTimeline = false
    @Volatile
    private var nextAutoRoamAtMs: Long = System.currentTimeMillis() + 6_500L
    @Volatile
    private var autonomousSleepStartedAtMs: Long = 0L
    @Volatile
    private var manualClipInspecting: Boolean = false

    init {
        refreshCatalogsAndSnapshots()
        refreshCustomPosesAndAnimations()
        restorePersistedState()
        startPetSimulationTicker()
        startProximityHintTicker()
        startAutonomousRoamLoop()
        soundManager.onSoundTriggeredForRecording = { assetPath ->
            if (isCapturingTimeline) {
                synchronized(recordedAudioCues) {
                    if (recordedAudioCues.size < 128) {
                        recordedAudioCues.add(RecordedAudioCue(latestRecordSampleTimeSec, assetPath))
                    }
                }
            }
        }
    }

    fun registerActiveSurface(surfaceView: SurfaceView?) {
        activeSurfaceView = surfaceView
    }

    fun registerFrameSampleProvider(provider: (() -> RecordedFrameSample?)?) {
        activeFrameSampleProvider = provider
    }

    fun updateViewportDimensions(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            _uiState.update { st ->
                if (st.viewportWidthPx == widthPx && st.viewportHeightPx == heightPx) st
                else st.copy(viewportWidthPx = widthPx, viewportHeightPx = heightPx)
            }
        }
    }

    private fun refreshCatalogsAndSnapshots() {
        val pals = assetCatalog.loadPalCatalog()
        val envs = assetCatalog.loadEnvironmentCatalog()
        val snapshots = captureManager.loadSavedSnapshots()
        val recordings = captureManager.loadSavedRecordings()
        val careIcons = PetInteraction.entries.associateWith { interaction ->
            assetCatalog.resolveCareIconPath(interaction.name)
        }
        val elementBadges = pals.associate { pal ->
            pal.id to assetCatalog.resolveElementBadgePaths(pal.id)
        }
        _uiState.update { state ->
            state.copy(
                pals = pals,
                environments = envs,
                snapshots = snapshots,
                recordedClips = recordings,
                careIconsByInteraction = careIcons,
                elementBadgePathsByPal = elementBadges,
            )
        }
    }

    override fun onCleared() {
        isCapturingTimeline = false
        recordingTimerJob?.cancel()
        captureManager.cancelRecordingSilently()
        soundManager.release()
        super.onCleared()
    }

    private fun restorePersistedState() {
        viewModelScope.launch {
            val saved: PersistedAppState = preferencesRepo.appStateFlow.first()
            val now = System.currentTimeMillis()
            val syncedStats = PetGameEngine.applyElapsedTime(saved.petStats, now).copy(isSleeping = false)
            preferencesRepo.savePetStats(syncedStats)
            navController.moveSpeedScale = saved.walkSpeedScale
            navController.lookSensitivityScale = saved.lookSensitivityScale

            val initialAction = PetActionState.IDLE
            _uiState.update { state ->
                val validPalId = if (state.pals.any { it.id == saved.selectedPalId }) {
                    saved.selectedPalId
                } else {
                    state.pals.firstOrNull()?.id ?: "pal_gloopie"
                }
                val validEnvId = if (state.environments.any { it.id == saved.selectedEnvironmentId }) {
                    saved.selectedEnvironmentId
                } else {
                    state.environments.firstOrNull()?.id ?: "env_meadow"
                }
                val idleIdx = AnimationClipMapper.resolveClipIndexForState(
                    clips = state.discoveredClips,
                    targetState = PetActionState.IDLE,
                    manualOverrides = saved.clipOverridesByPal[validPalId].orEmpty(),
                ) ?: state.playbackConfig.selectedClipIndex
                val isWorld = saved.prototypeMode == RendererPrototypeMode.PET_WORLD
                state.copy(
                    selectedPalId = validPalId,
                    selectedEnvironmentId = validEnvId,
                    prototypeMode = saved.prototypeMode,
                    shaderMode = ShaderVisualMode.PBR_NATIVE,
                    timeOfDayMode = saved.timeOfDayMode,
                    soundMuted = saved.soundMuted,
                    walkSpeedScale = saved.walkSpeedScale,
                    lookSensitivityScale = saved.lookSensitivityScale,
                    lightingProfile = PetGameEngine.resolveLighting(saved.timeOfDayMode),
                    petStats = syncedStats,
                    currentActionState = initialAction,
                    clipOverridesByPal = saved.clipOverridesByPal,
                    activeCustomParsedAnim = null,
                    activePoseGizmoNormPos = null,
                    playbackConfig = state.playbackConfig.copy(
                        selectedClipIndex = idleIdx,
                        eyeExpression = if (isWorld) PalEyeExpression.AUTO else state.playbackConfig.eyeExpression,
                        poseModeEnabled = if (isWorld) false else state.playbackConfig.poseModeEnabled,
                        boneRotationsDeg = if (isWorld) emptyMap() else state.playbackConfig.boneRotationsDeg,
                        activePoseId = if (isWorld) null else state.playbackConfig.activePoseId,
                        activeCustomAnimationId = if (isWorld) null else state.playbackConfig.activeCustomAnimationId,
                    ),
                )
            }
        }
    }

    /**
     * Runs a gentle background tick every 15 seconds while the app is open:
     * - Updates real-time stat decay/sleep recovery
     * - Refreshes automatic clock-driven day/night lighting if [TimeOfDayMode.AUTO_SYSTEM] is selected
     */
    private fun startPetSimulationTicker() {
        viewModelScope.launch {
            while (true) {
                delay(15_000L)
                val now = System.currentTimeMillis()
                val current = _uiState.value
                val updatedStats = PetGameEngine.applyElapsedTime(current.petStats, now)
                val updatedLighting = PetGameEngine.resolveLighting(current.timeOfDayMode)
                preferencesRepo.savePetStats(updatedStats)
                _uiState.update { state ->
                    state.copy(
                        petStats = updatedStats,
                        lightingProfile = updatedLighting,
                    )
                }
            }
        }
    }

    private fun startProximityHintTicker() {
        viewModelScope.launch {
            while (true) {
                delay(180L)
                val st = _uiState.value
                if (st.prototypeMode == RendererPrototypeMode.PET_WORLD) {
                    val hint = navController.computeContextualActionLabel(
                        navMode = st.cameraNavMode,
                        isPalSleeping = st.currentActionState == PetActionState.SLEEP,
                    )
                    if (hint != st.nearbyHint) {
                        _uiState.update { it.copy(nearbyHint = hint) }
                    }
                } else if (st.nearbyHint != null) {
                    _uiState.update { it.copy(nearbyHint = null) }
                }
            }
        }
    }

    private fun scheduleNextAutoRoam(minMs: Long = 6_000L, maxMs: Long = 10_500L) {
        nextAutoRoamAtMs = System.currentTimeMillis() + kotlin.random.Random.nextLong(minMs, maxMs + 1L)
    }

    private fun startAutonomousRoamLoop() {
        viewModelScope.launch {
            while (true) {
                delay(950L)
                val st = _uiState.value
                if (st.prototypeMode != RendererPrototypeMode.PET_WORLD) continue
                if (!st.autonomousAiEnabled) continue
                if (st.isCarryingPal || navController.isCarryingPal || navController.palWalkingToTarget) continue
                if (manualClipInspecting || st.discoveredClips.isEmpty()) continue
                if (!st.playbackConfig.isPlaying || st.playbackConfig.manualNormalizedTime != null) continue

                // Wake automatically from autonomous / bed nap after a cozy rest
                if (st.currentActionState == PetActionState.SLEEP) {
                    val sleptMs = if (autonomousSleepStartedAtMs > 0L) {
                        System.currentTimeMillis() - autonomousSleepStartedAtMs
                    } else 0L
                    if (autonomousSleepStartedAtMs > 0L && (sleptMs > 12_000L || st.petStats.energy >= 96f)) {
                        autonomousSleepStartedAtMs = 0L
                        wakeUpPalCleanly()
                    }
                    continue
                }

                if (st.currentActionState != PetActionState.IDLE) continue
                if (st.activeSequenceQueue.isNotEmpty() || st.activePropAssetPath != null) continue
                if (System.currentTimeMillis() < nextAutoRoamAtMs) continue

                val roll = kotlin.random.Random.nextFloat()

                // 1. Follow visitor or trot eagerly toward a held treat/sphere in 1P/3P
                if (st.cameraNavMode != CameraNavMode.ORBIT && (st.followVisitorEnabled || navController.heldWorldItem != null)) {
                    val distToVisitor = hypot(navController.playerX - navController.palX, navController.playerZ - navController.palZ)
                    if (distToVisitor > 1.95f) {
                        val ang = atan2(
                            (navController.palZ - navController.playerZ).toDouble(),
                            (navController.palX - navController.playerX).toDouble(),
                        )
                        val destX = (navController.playerX + cos(ang) * 1.35).toFloat().coerceIn(-3.1f, 3.1f)
                        val destZ = (navController.playerZ + sin(ang) * 1.35).toFloat().coerceIn(-3.1f, 3.1f)
                        walkAiToPoint(
                            x = destX,
                            z = destZ,
                            activity = AutonomousAiActivity.APPROACHING_PLAYER,
                            banner = if (navController.heldWorldItem != null) {
                                "Gloopie spotted your ${navController.heldWorldItem!!.displayName}!"
                            } else null,
                        ) {
                            scheduleNextAutoRoam(4_200L, 7_000L)
                            if (navController.heldWorldItem != null) {
                                triggerPetInteraction(PetInteraction.WAVE, keepPosition = true)
                            } else {
                                transitionToIdleCleanly()
                            }
                        }
                        continue
                    }
                }

                // 2. Needs-driven interactive station visit (Bed/Cushion, Water Pool, Play Ring, Snack Area)
                val chosenStation: WorldStation? = when {
                    st.petStats.energy < 42f || (st.lightingProfile.isNight && st.petStats.energy < 70f && roll < 0.45f) ->
                        WorldNavigationController.WORLD_STATIONS.firstOrNull {
                            it.id == if (roll < 0.5f) "station_bed" else "station_nap"
                        }
                    st.petStats.cleanliness < 58f || roll < 0.24f ->
                        WorldNavigationController.WORLD_STATIONS.firstOrNull { it.id == "station_tidepool" }
                    st.petStats.mood < 72f && roll < 0.48f ->
                        WorldNavigationController.WORLD_STATIONS.firstOrNull { it.id == "station_play" }
                    st.petStats.hunger < 55f && roll < 0.62f ->
                        WorldNavigationController.WORLD_STATIONS.firstOrNull { it.id == "station_snack" }
                    else -> null
                }

                if (chosenStation != null) {
                    val distStation = hypot(chosenStation.worldX - navController.palX, chosenStation.worldZ - navController.palZ)
                    if (distStation > 0.7f) {
                        val activity = when (chosenStation.interaction) {
                            PetInteraction.BED, PetInteraction.NAP -> AutonomousAiActivity.SLEEPING
                            PetInteraction.SPLASH -> AutonomousAiActivity.BATHING
                            PetInteraction.PLAY -> AutonomousAiActivity.PLAYING
                            else -> AutonomousAiActivity.GOING_TO_STATION
                        }
                        // Keep autonomous station visits inside the visible Orbit plaza when in Orbit camera
                        val rawX = chosenStation.worldX
                        val rawZ = chosenStation.worldZ
                        val destX: Float
                        val destZ: Float
                        if (st.cameraNavMode == CameraNavMode.ORBIT) {
                            destX = (rawX * 0.65f).coerceIn(-1.10f, 1.10f)
                            destZ = (rawZ * 0.65f).coerceIn(-1.15f, 0.85f)
                        } else {
                            val approachScale = if (hypot(rawX, rawZ) > 1.85f) 0.78f else 0.90f
                            destX = rawX * approachScale
                            destZ = rawZ * approachScale
                        }
                        walkAiToPoint(
                            x = destX,
                            z = destZ,
                            activity = AutonomousAiActivity.GOING_TO_STATION,
                            banner = null,
                        ) {
                            _uiState.update { it.copy(aiActivityLabel = activity.label) }
                            if (chosenStation.interaction == PetInteraction.BED || chosenStation.interaction == PetInteraction.NAP) {
                                autonomousSleepStartedAtMs = System.currentTimeMillis()
                            }
                            if (chosenStation.id == "station_snack") {
                                triggerPetInteraction(PetInteraction.WAVE, keepPosition = true)
                            } else {
                                triggerPetInteraction(chosenStation.interaction, keepPosition = true)
                            }
                        }
                        continue
                    }
                }

                // 3. Calm in-place wave or scenic center-plaza stroll
                if (roll < 0.22f) {
                    scheduleNextAutoRoam(6_500L, 10_500L)
                    _uiState.update { it.copy(aiActivityLabel = AutonomousAiActivity.IDLE_OBSERVE.label) }
                    triggerPetInteraction(PetInteraction.WAVE, keepPosition = true)
                    continue
                }

                val dest = pickScenicRoamPoint(navController.palX, navController.palZ, st.cameraNavMode == CameraNavMode.ORBIT)
                walkAiToPoint(
                    x = dest.first,
                    z = dest.second,
                    activity = AutonomousAiActivity.ROAMING,
                    banner = null,
                ) {
                    scheduleNextAutoRoam(6_000L, 11_000L)
                    transitionToIdleCleanly()
                }
            }
        }
    }

    private fun walkAiToPoint(
        x: Float,
        z: Float,
        activity: AutonomousAiActivity,
        banner: String?,
        onArrived: () -> Unit,
    ) {
        val st = _uiState.value
        val overrides = st.clipOverridesByPal[st.selectedPalId].orEmpty()
        val walkIdx = AnimationClipMapper.resolveClipIndexForState(
            clips = st.discoveredClips,
            targetState = PetActionState.WALK,
            manualOverrides = overrides,
        ) ?: return
        _uiState.update { cur ->
            cur.copy(
                currentActionState = PetActionState.WALK,
                aiActivityLabel = activity.label,
                reactionBanner = banner ?: cur.reactionBanner,
                playbackConfig = cur.playbackConfig.copy(
                    selectedClipIndex = walkIdx,
                    loopEnabled = true,
                    isPlaying = true,
                    manualNormalizedTime = null,
                    activeCustomAnimationId = null,
                ),
                activeCustomParsedAnim = null,
            )
        }
        if (banner != null) showReactionBanner(banner)
        navController.walkPalToPoint(x, z, facePlayerOnArrival = (activity == AutonomousAiActivity.APPROACHING_PLAYER)) {
            onArrived()
        }
    }

    private fun pickScenicRoamPoint(curX: Float, curZ: Float, keepInOrbitFrame: Boolean = false): Pair<Float, Float> {
        val cozySpots = listOf(
            0.0f to 0.0f,
            0.75f to 0.45f,
            -0.75f to 0.45f,
            0.85f to -0.55f,
            -0.85f to -0.50f,
            0.20f to 0.75f,
            -0.35f to -0.85f,
            0.90f to 0.15f,
        )
        repeat(8) { idx ->
            val candidate = if (idx < 3 && kotlin.random.Random.nextFloat() < 0.6f) {
                cozySpots.random()
            } else {
                val ang = kotlin.random.Random.nextDouble(0.0, 2.0 * kotlin.math.PI)
                val maxR = if (keepInOrbitFrame) 1.05 else 1.55
                val r = kotlin.random.Random.nextDouble(0.55, maxR)
                val rx = (kotlin.math.cos(ang) * r).toFloat()
                val rz = (kotlin.math.sin(ang) * r).toFloat()
                if (keepInOrbitFrame) rx.coerceIn(-1.05f, 1.05f) to rz.coerceIn(-1.05f, 0.80f) else rx to rz
            }
            val distFromCur = kotlin.math.hypot(candidate.first - curX, candidate.second - curZ)
            val clearOfStations = WorldNavigationController.WORLD_STATIONS.all { st ->
                kotlin.math.hypot(candidate.first - st.worldX, candidate.second - st.worldZ) >= 1.10f
            }
            if (distFromCur >= 0.85f && clearOfStations) {
                return candidate
            }
        }
        return (if (curX >= 0f) -0.75f else 0.75f) to (if (curZ >= 0f) -0.60f else 0.50f)
    }

    fun selectPal(palId: String) {
        if (_uiState.value.selectedPalId == palId) return
        transientReactionJob?.cancel()
        navController.cancelPalWalk()
        navController.isCarryingPal = false
        navController.heldWorldItem = null
        navController.palX = 0f
        navController.palZ = 0f
        navController.palYawDeg = 0f
        _uiState.update { state ->
            state.copy(
                selectedPalId = palId,
                currentActionState = PetActionState.IDLE,
                activePropAssetPath = null,
                heldWorldItem = null,
                isCarryingPal = false,
                activeSequenceQueue = emptyList(),
                discoveredClips = emptyList(),
                activeCustomParsedAnim = null,
                activePoseGizmoNormPos = null,
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = 0,
                    manualNormalizedTime = null,
                    isPlaying = true,
                    poseModeEnabled = false,
                    boneRotationsDeg = emptyMap(),
                    activePoseId = null,
                    activeCustomAnimationId = null,
                ),
            )
        }
        viewModelScope.launch { preferencesRepo.saveSelectedPal(palId) }
    }

    fun selectEnvironment(envId: String) {
        _uiState.update { it.copy(selectedEnvironmentId = envId) }
        viewModelScope.launch { preferencesRepo.saveSelectedEnvironment(envId) }
    }

    fun selectPrototypeMode(mode: RendererPrototypeMode) {
        if (_uiState.value.prototypeMode == mode) return
        val applySwitch: () -> Unit = {
            manualClipInspecting = false
            navController.isCarryingPal = false
            navController.heldWorldItem = null
            scheduleNextAutoRoam(3_000L, 5_000L)
            _uiState.update { state ->
                val resetEyes = if (mode == RendererPrototypeMode.PET_WORLD) {
                    PalEyeExpression.AUTO
                } else {
                    state.playbackConfig.eyeExpression
                }
                val resolvedClip = if (mode == RendererPrototypeMode.PET_WORLD && state.discoveredClips.isNotEmpty()) {
                    val overrides = state.clipOverridesByPal[state.selectedPalId].orEmpty()
                    AnimationClipMapper.resolveClipIndexForState(state.discoveredClips, PetActionState.IDLE, overrides)
                        ?: state.playbackConfig.selectedClipIndex
                } else {
                    state.playbackConfig.selectedClipIndex
                }
                state.copy(
                    prototypeMode = mode,
                    currentActionState = if (mode == RendererPrototypeMode.PET_WORLD) PetActionState.IDLE else state.currentActionState,
                    activePropAssetPath = if (mode == RendererPrototypeMode.PET_WORLD) null else state.activePropAssetPath,
                    isCarryingPal = false,
                    heldWorldItem = null,
                    activeCustomParsedAnim = null,
                    activePoseGizmoNormPos = null,
                    playbackConfig = state.playbackConfig.copy(
                        selectedClipIndex = resolvedClip,
                        loopEnabled = true,
                        isPlaying = true,
                        manualNormalizedTime = null,
                        autoTurntable = if (mode == RendererPrototypeMode.PET_WORLD) false else state.playbackConfig.autoTurntable,
                        eyeExpression = resetEyes,
                        poseModeEnabled = false,
                        boneRotationsDeg = emptyMap(),
                        activePoseId = null,
                        activeCustomAnimationId = null,
                    ),
                )
            }
            viewModelScope.launch { preferencesRepo.savePrototypeMode(mode) }
        }
        if (isCapturingTimeline || captureManager.isRecording()) {
            viewModelScope.launch {
                finalizeActiveRecording()
                applySwitch()
            }
        } else {
            applySwitch()
        }
    }

    fun selectCameraNavMode(mode: CameraNavMode) {
        if (_uiState.value.cameraNavMode == mode) return
        navController.moveInputX = 0f
        navController.moveInputY = 0f
        if (mode != CameraNavMode.ORBIT && kotlin.math.hypot(navController.playerX - navController.palX, navController.playerZ - navController.palZ) < 1.2f) {
            navController.resetVisitorPosition()
        }
        _uiState.update { it.copy(cameraNavMode = mode) }
        showStatusToast(
            when (mode) {
                CameraNavMode.ORBIT -> "Orbit & Pan camera (drag/pinch)"
                CameraNavMode.FIRST_PERSON -> "1P POV: Move & look at the same time, tap items or Gloopie!"
                CameraNavMode.THIRD_PERSON -> "3P Buddy: Walk around island, pick up items or Gloopie!"
            }
        )
    }

    fun setWalkSpeedScale(scale: Float) {
        val clamped = scale.coerceIn(0.30f, 2.0f)
        navController.moveSpeedScale = clamped
        _uiState.update { it.copy(walkSpeedScale = clamped) }
        viewModelScope.launch { preferencesRepo.saveWalkSpeedScale(clamped) }
    }

    fun setLookSensitivityScale(scale: Float) {
        val clamped = scale.coerceIn(0.25f, 2.0f)
        navController.lookSensitivityScale = clamped
        _uiState.update { it.copy(lookSensitivityScale = clamped) }
        viewModelScope.launch { preferencesRepo.saveLookSensitivityScale(clamped) }
    }

    fun resetCamera() {
        _uiState.update { it.copy(cameraResetNonce = it.cameraResetNonce + 1) }
    }

    fun bringPalToCenter() {
        if (navController.isCarryingPal) {
            putDownPalAt(0f, 0f, station = null)
        } else {
            handleEmptyGroundTap(0f, 0f)
        }
        showStatusToast("Calling ${uiState.value.activePal?.displayName ?: "Gloopie"} to plaza...")
    }

    fun toggleGrid() {
        val next = !_uiState.value.playbackConfig.showGrid
        _uiState.update { it.copy(playbackConfig = it.playbackConfig.copy(showGrid = next)) }
    }

    fun toggleAutoFlow() {
        val next = !_uiState.value.playbackConfig.autoFlowToIdle
        _uiState.update { it.copy(playbackConfig = it.playbackConfig.copy(autoFlowToIdle = next)) }
    }

    fun setEyeExpression(expression: PalEyeExpression) {
        _uiState.update { it.copy(playbackConfig = it.playbackConfig.copy(eyeExpression = expression)) }
    }

    fun toggleAutoBlink() {
        val next = !_uiState.value.playbackConfig.autoBlinkEnabled
        _uiState.update { it.copy(playbackConfig = it.playbackConfig.copy(autoBlinkEnabled = next)) }
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.soundMuted
        _uiState.update { it.copy(soundMuted = nextMuted) }
        if (!nextMuted) {
            soundManager.playCaptureCue(muted = false)
        } else {
            soundManager.triggerHaptic(light = true)
        }
        showStatusToast(if (nextMuted) "Sound muted" else "Sound effects enabled")
        viewModelScope.launch { preferencesRepo.saveSoundMuted(nextMuted) }
    }

    fun selectShaderMode(mode: ShaderVisualMode) {
        _uiState.update { it.copy(shaderMode = mode) }
        viewModelScope.launch { preferencesRepo.saveShaderMode(mode) }
    }

    fun selectTimeOfDayMode(mode: TimeOfDayMode) {
        _uiState.update {
            it.copy(
                timeOfDayMode = mode,
                lightingProfile = PetGameEngine.resolveLighting(mode),
            )
        }
        viewModelScope.launch { preferencesRepo.saveTimeOfDayMode(mode) }
    }

    /**
     * Called by whichever 3D renderer just finished parsing a `.glb` asset.
     * Populates the UI clip list dynamically and selects the best initial clip for the current
     * [PetActionState] (or index 0 in Studio mode).
     */
    fun onModelLoaded(
        diagnostics: ModelDiagnostics,
        clipNames: List<String>,
        clipDurationsSec: List<Float>,
    ) {
        val clips = AnimationClipMapper.buildClipCatalog(clipNames, clipDurationsSec)
        val currentState = _uiState.value
        val palId = currentState.selectedPalId
        val overrides = currentState.clipOverridesByPal[palId].orEmpty()

        val initialIndex = if (currentState.prototypeMode == RendererPrototypeMode.PET_WORLD) {
            AnimationClipMapper.resolveClipIndexForState(
                clips = clips,
                targetState = currentState.currentActionState,
                manualOverrides = overrides,
            ) ?: 0
        } else {
            AnimationClipMapper.resolveClipIndexForState(
                clips = clips,
                targetState = PetActionState.IDLE,
                manualOverrides = overrides,
            ) ?: 0
        }

        val initialClip = clips.getOrNull(initialIndex)
        _uiState.update { state ->
            state.copy(
                diagnostics = diagnostics.copy(clipNames = clips.map { it.name }),
                discoveredClips = clips,
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = initialIndex,
                    loopEnabled = initialClip?.loopByDefault ?: true,
                    manualNormalizedTime = null,
                    isPlaying = true,
                    morphWeights = List(diagnostics.morphTargetNames.size) { 0f },
                ),
            )
        }
    }

    fun onModelLoadError(sourceLabel: String, message: String) {
        _uiState.update { state ->
            state.copy(
                diagnostics = ModelDiagnostics(
                    sourceLabel = sourceLabel,
                    isPlaceholder = false,
                    errorMessage = message,
                ),
                discoveredClips = emptyList(),
            )
        }
        showStatusToast("Model error: $message")
    }

    /**
     * Walks Gloopie smoothly over to a tapped island landmark ([WorldStation]) and triggers
     * its corresponding toy/prop interaction on arrival.
     */
    fun handleWorldStationTap(station: WorldStation) {
        manualClipInspecting = false
        scheduleNextAutoRoam(7_000L, 10_000L)
        if (navController.isCarryingPal) {
            putDownPalAt(station.worldX, station.worldZ, station = station)
            return
        }
        val current = _uiState.value
        if (current.currentActionState == PetActionState.SLEEP &&
            (station.interaction == PetInteraction.BED || station.interaction == PetInteraction.NAP)
        ) {
            wakeUpPalCleanly()
            return
        }

        transientReactionJob?.cancel()
        val clips = current.discoveredClips
        val overrides = current.clipOverridesByPal[current.selectedPalId].orEmpty()
        val walkIdx = AnimationClipMapper.resolveClipIndexForState(
            clips = clips,
            targetState = PetActionState.WALK,
            manualOverrides = overrides,
        ) ?: 0

        _uiState.update { st ->
            st.copy(
                currentActionState = PetActionState.WALK,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                reactionBanner = "Heading to ${station.label}...",
                playbackConfig = st.playbackConfig.copy(
                    selectedClipIndex = walkIdx,
                    loopEnabled = true,
                    isPlaying = true,
                    manualNormalizedTime = null,
                ),
            )
        }
        showReactionBanner("Heading to ${station.label}...")
        navController.walkPalToPoint(station.worldX, station.worldZ, facePlayerOnArrival = true) {
            triggerPetInteraction(station.interaction, keepPosition = true)
        }
    }

    /**
     * Walks Gloopie calmly to a tapped spot on the island floor (or sets her down if carried).
     */
    fun handleEmptyGroundTap(hitX: Float, hitZ: Float) {
        manualClipInspecting = false
        scheduleNextAutoRoam(6_000L, 9_000L)
        if (navController.isCarryingPal) {
            putDownPalAt(hitX, hitZ, station = null)
            return
        }
        transientReactionJob?.cancel()
        val clips = _uiState.value.discoveredClips
        val overrides = _uiState.value.clipOverridesByPal[_uiState.value.selectedPalId].orEmpty()
        val walkIdx = AnimationClipMapper.resolveClipIndexForState(
            clips = clips,
            targetState = PetActionState.WALK,
            manualOverrides = overrides,
        ) ?: 0

        _uiState.update { st ->
            st.copy(
                currentActionState = PetActionState.WALK,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                playbackConfig = st.playbackConfig.copy(
                    selectedClipIndex = walkIdx,
                    loopEnabled = true,
                    isPlaying = true,
                    manualNormalizedTime = null,
                ),
            )
        }
        navController.walkPalToPoint(hitX, hitZ) {
            transitionToIdleCleanly()
        }
    }

    fun handleTapPal() {
        val current = _uiState.value
        when {
            navController.isCarryingPal -> putDownPalAt(navController.palX, navController.palZ, station = null)
            navController.heldWorldItem != null -> giveHeldItemToPal()
            current.currentActionState == PetActionState.SLEEP -> wakeUpPalCleanly()
            else -> triggerPetInteraction(PetInteraction.PET, keepPosition = true)
        }
    }

    fun pickUpWorldItem(kind: WorldItemKind) {
        if (navController.isCarryingPal) {
            showStatusToast("Set Gloopie down first before picking up ${kind.displayName}")
            return
        }
        navController.heldWorldItem = kind
        navController.triggerHandReach()
        soundManager.playInteractionKey("wave", _uiState.value.soundMuted, lightHaptic = true)
        _uiState.update { it.copy(heldWorldItem = kind) }
        showReactionBanner("Picked up ${kind.displayName}! Tap Gloopie to give")
    }

    fun giveHeldItemToPal() {
        val held = navController.heldWorldItem ?: return
        navController.heldWorldItem = null
        navController.markWorldItemRespawn(held, delayMs = 5000L)
        navController.triggerHandReach()
        // Face Gloopie gently toward visitor so aligned food lands directly in front of her mouth
        val lookX = navController.playerX - navController.palX
        val lookZ = navController.playerZ - navController.palZ
        if (kotlin.math.hypot(lookX, lookZ) > 0.2f) {
            navController.palYawDeg = Math.toDegrees(kotlin.math.atan2(lookX.toDouble(), lookZ.toDouble())).toFloat()
        }
        _uiState.update { it.copy(heldWorldItem = null) }
        triggerPetInteraction(held.interaction, keepPosition = true)
    }

    fun performContextualWorldAction() {
        val current = _uiState.value
        if (navController.isCarryingPal) {
            val dropStation = if (current.cameraNavMode != CameraNavMode.ORBIT) {
                navController.findNearestDropStationToPlayer()
            } else {
                null
            }
            if (dropStation != null) {
                putDownPalAt(dropStation.worldX, dropStation.worldZ, station = dropStation)
            } else {
                putDownPalAt(navController.palX, navController.palZ, station = null)
            }
            return
        }
        if (navController.heldWorldItem != null) {
            giveHeldItemToPal()
            return
        }
        if (current.cameraNavMode != CameraNavMode.ORBIT) {
            val nearItem = navController.findNearestItemToPlayer(1.55f)
            val distToPal = kotlin.math.hypot(navController.palX - navController.playerX, navController.palZ - navController.playerZ)
            if (nearItem != null && kotlin.math.hypot(nearItem.homeX - navController.playerX, nearItem.homeZ - navController.playerZ) <= distToPal) {
                pickUpWorldItem(nearItem)
                return
            }
            if (distToPal <= 1.85f) {
                if (current.currentActionState == PetActionState.SLEEP) wakeUpPalCleanly() else pickUpPal()
                return
            }
            val nearStation = navController.findNearestDropStationToPlayer(1.65f)
            if (nearStation != null) {
                handleWorldStationTap(nearStation)
                return
            }
        }
        pickUpPal()
    }

    private fun pickUpPal() {
        transientReactionJob?.cancel()
        navController.cancelPalWalk()
        navController.isCarryingPal = true
        navController.heldWorldItem = null
        navController.triggerHandReach()

        val current = _uiState.value
        val clips = current.discoveredClips
        val overrides = current.clipOverridesByPal[current.selectedPalId].orEmpty()
        val fishingIdx = clips.indexOfFirst { it.name.contains("FishingCaught", ignoreCase = true) }
            .takeIf { it >= 0 }
            ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.PICKED_UP, overrides)
            ?: current.playbackConfig.selectedClipIndex

        soundManager.playInteractionKey("pickup", current.soundMuted, lightHaptic = false)
        val banner = "Picked up Gloopie! Tap Bed, Pool, or Ground"
        _uiState.update { st ->
            st.copy(
                currentActionState = PetActionState.PICKED_UP,
                activePropAssetPath = null,
                heldWorldItem = null,
                isCarryingPal = true,
                activeSequenceQueue = emptyList(),
                reactionBanner = banner,
                interactionLog = (listOf("Pick Up: $banner") + st.interactionLog).take(16),
                playbackConfig = st.playbackConfig.copy(
                    selectedClipIndex = fishingIdx,
                    loopEnabled = true,
                    isPlaying = true,
                    manualNormalizedTime = null,
                ),
            )
        }
        showReactionBanner(banner)
    }

    private fun putDownPalAt(x: Float, z: Float, station: WorldStation?) {
        navController.isCarryingPal = false
        navController.palX = x
        navController.palZ = z
        navController.triggerHandReach()
        soundManager.playInteractionKey("putdown", _uiState.value.soundMuted, lightHaptic = true)
        _uiState.update { it.copy(isCarryingPal = false) }
        if (station != null) {
            triggerPetInteraction(station.interaction, keepPosition = true)
        } else {
            transitionToIdleCleanly()
            showReactionBanner("Set Gloopie down gently!")
        }
    }

    private fun wakeUpPalCleanly() {
        transientReactionJob?.cancel()
        navController.isCarryingPal = false
        val current = _uiState.value
        val clips = current.discoveredClips
        val overrides = current.clipOverridesByPal[current.selectedPalId].orEmpty()
        val sleepEndIdx = clips.indexOfFirst { it.name.contains("SleepEnd", ignoreCase = true) }
            .takeIf { it >= 0 }
            ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.WAVE, overrides)
            ?: current.playbackConfig.selectedClipIndex

        soundManager.playInteractionKey("wave", current.soundMuted, lightHaptic = true)
        val banner = "Woke up refreshed!"
        _uiState.update { st ->
            st.copy(
                currentActionState = PetActionState.WAVE,
                activePropAssetPath = current.activePropAssetPath,
                isCarryingPal = false,
                activeSequenceQueue = emptyList(),
                reactionBanner = banner,
                interactionLog = (listOf("Wake: $banner") + st.interactionLog).take(16),
                playbackConfig = st.playbackConfig.copy(
                    selectedClipIndex = sleepEndIdx,
                    loopEnabled = false,
                    isPlaying = true,
                    manualNormalizedTime = null,
                ),
            )
        }
        showReactionBanner(banner)
    }

    /**
     * Triggers an interactive toy, prop, emote, or multi-stage skill in Pet World.
     * Supports chained animation sequences (e.g. SleepStart -> SleepLoop, InkJet Start -> Loop -> End)
     * that flow naturally without freezing mid-action.
     */
    fun triggerPetInteraction(
        interaction: PetInteraction,
        keepPosition: Boolean = false,
    ) {
        if (interaction == PetInteraction.PICK_UP) {
            if (navController.isCarryingPal) {
                putDownPalAt(navController.palX, navController.palZ, station = null)
            } else {
                pickUpPal()
            }
            return
        }

        val currentBefore = _uiState.value
        if ((interaction == PetInteraction.NAP || interaction == PetInteraction.BED) &&
            currentBefore.currentActionState == PetActionState.SLEEP
        ) {
            wakeUpPalCleanly()
            return
        }

        navController.isCarryingPal = false
        manualClipInspecting = false
        scheduleNextAutoRoam(6_500L, 9_500L)
        transientReactionJob?.cancel()
        if (!keepPosition) {
            navController.cancelPalWalk()
        }

        val current = _uiState.value
        val clips = current.discoveredClips
        val overrides = current.clipOverridesByPal[current.selectedPalId].orEmpty()
        val isSleepInteraction = interaction == PetInteraction.NAP || interaction == PetInteraction.BED

        val resolvedClip = when (interaction) {
            PetInteraction.BONK -> clips.indexOfFirst { it.name.contains("_Hit", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, interaction.targetActionState, overrides)
            PetInteraction.INKJET -> clips.indexOfFirst { it.name.contains("InkJet_Start", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.SPLASH, overrides)
            PetInteraction.JUMP, PetInteraction.PLAY -> clips.indexOfFirst { it.name.contains("JumpStart", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.PLAY, overrides)
            PetInteraction.SPLASH -> clips.indexOfFirst { it.name.contains("_Spa", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.SPLASH, overrides)
            PetInteraction.NAP, PetInteraction.BED -> clips.indexOfFirst { it.name.contains("SleepStart", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.SLEEP, overrides)
            else -> AnimationClipMapper.resolveClipIndexForState(clips, interaction.targetActionState, overrides)
        } ?: current.playbackConfig.selectedClipIndex

        // Build seamless sequence queue for multi-stage animations (including SleepStart -> looping SleepLoop!)
        val chainQueue: List<Pair<Int, Boolean>> = when (interaction) {
            PetInteraction.INKJET -> buildChainSteps(clips, listOf("InkJet_Loop", "InkJet_End"))
            PetInteraction.JUMP, PetInteraction.PLAY -> {
                val firstName = clips.getOrNull(resolvedClip)?.name.orEmpty()
                if (firstName.contains("JumpStart", ignoreCase = true)) {
                    buildChainSteps(clips, listOf("JumpLoop", "JumpEnd"))
                } else {
                    emptyList()
                }
            }
            PetInteraction.BONK -> buildChainSteps(clips, listOf("GetUp_FrontDown"))
            PetInteraction.NAP, PetInteraction.BED -> {
                val loopIdx = clips.indexOfFirst { it.name.contains("SleepLoop", ignoreCase = true) }
                    .takeIf { it >= 0 }
                    ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.SLEEP, overrides)
                val firstName = clips.getOrNull(resolvedClip)?.name.orEmpty()
                if (loopIdx != null && firstName.contains("SleepStart", ignoreCase = true)) {
                    listOf(loopIdx to true)
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }

        val clipObj = clips.getOrNull(resolvedClip)
        val banner = when (interaction) {
            PetInteraction.PET -> "Happy squishes!"
            PetInteraction.FEED -> "Nom nom! Pal Berry"
            PetInteraction.CAKE -> "Freshly baked Bread!"
            PetInteraction.PLAY -> "Pal Sphere Bounce!"
            PetInteraction.NAP -> "Cozy Cushion Nap..."
            PetInteraction.BED -> "Cozy Straw Bed Rest..."
            PetInteraction.WAVE -> "Gloopie waves hello!"
            PetInteraction.SPLASH -> "Pool Splash Time!"
            PetInteraction.PICK_UP -> "Picked up Gloopie!"
            PetInteraction.INKJET -> "InkJet Burst Combo!"
            PetInteraction.JUMP -> "Bouncy Hop & Land!"
            PetInteraction.BONK -> "Boop! Back up again!"
        }

        val cueKey = when (interaction) {
            PetInteraction.CAKE -> "cake"
            PetInteraction.BED -> "bed"
            PetInteraction.INKJET -> "inkjet"
            PetInteraction.JUMP -> "jump"
            PetInteraction.BONK -> "bonk"
            PetInteraction.FEED -> "eat"
            else -> interaction.name.lowercase()
        }
        soundManager.playInteractionKey(cueKey, current.soundMuted, lightHaptic = interaction == PetInteraction.WAVE)

        val logEntry = "${interaction.label}: $banner"
        val loopClip = if (isSleepInteraction) {
            chainQueue.isEmpty()
        } else {
            chainQueue.isEmpty() && interaction.targetActionState.shouldLoopInGame
        }
        val simResult = PetGameEngine.performInteraction(
            currentStats = current.petStats,
            interaction = interaction,
            nowEpochMs = System.currentTimeMillis(),
        )
        if (simResult.leveledUp) {
            soundManager.playLevelUp(current.soundMuted)
        }
        viewModelScope.launch { preferencesRepo.savePetStats(simResult.updatedStats) }

        android.util.Log.d(
            "GloopieAnimFlow",
            "Interaction=${interaction.name} clipIdx=$resolvedClip (${clipObj?.name}) loop=$loopClip chain=$chainQueue",
        )

        _uiState.update { state ->
            state.copy(
                petStats = simResult.updatedStats,
                currentActionState = interaction.targetActionState,
                activePropAssetPath = interaction.propAssetPath,
                isCarryingPal = false,
                activeSequenceQueue = chainQueue,
                reactionBanner = if (simResult.leveledUp) simResult.reactionBubble else banner,
                interactionLog = (listOf(logEntry) + state.interactionLog).take(16),
                activeCustomParsedAnim = null,
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = resolvedClip,
                    isPlaying = true,
                    loopEnabled = loopClip,
                    manualNormalizedTime = null,
                    activeCustomAnimationId = null,
                ),
            )
        }
        showReactionBanner(if (simResult.leveledUp) simResult.reactionBubble else banner)

        // Timed return to Idle only for looping toy showcase actions; non-loop clips and chained
        // sequences transition cleanly via onClipPlaybackCompleted() without overlapping timers.
        if (loopClip && !isSleepInteraction && chainQueue.isEmpty()) {
            val holdMs = ((clipObj?.durationSeconds ?: 2.4f).coerceIn(2.0f, 3.8f) * 1000L).toLong()
            transientReactionJob = viewModelScope.launch {
                delay(holdMs)
                transitionToIdleCleanly()
            }
        }
    }

    private fun buildChainSteps(clips: List<AnimationClipInfo>, suffixes: List<String>): List<Pair<Int, Boolean>> {
        return suffixes.mapNotNull { suffix ->
            val idx = clips.indexOfFirst { it.name.contains(suffix, ignoreCase = true) }
            if (idx >= 0) idx to false else null
        }
    }

    /**
     * Triggers a chained multi-stage animation sequence cleanly inside Filament Studio or World.
     */
    fun playAnimationSequence(preset: AnimationSequencePreset) {
        transientReactionJob?.cancel()
        navController.cancelPalWalk()
        val clips = _uiState.value.discoveredClips
        val indices = preset.clipSuffixChain.mapNotNull { suffix ->
            val idx = clips.indexOfFirst { it.name.contains(suffix, ignoreCase = true) }
            if (idx >= 0) idx to false else null
        }
        if (indices.isEmpty()) {
            showStatusToast("No matching clips found for ${preset.label}")
            return
        }
        val first = indices.first().first
        val remaining = indices.drop(1)
        _uiState.update { state ->
            state.copy(
                currentActionState = PetActionState.IDLE,
                activePropAssetPath = null,
                activeSequenceQueue = remaining,
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = first,
                    loopEnabled = false,
                    isPlaying = true,
                    manualNormalizedTime = null,
                ),
            )
        }
    }

    /**
     * Called by Filament renderers the instant a non-looping clip reaches its final keyframe.
     * Advances queued multi-part sequences or smoothly crossfades back to `Idle` so Gloopie
     * never freezes mid-pose!
     */
    fun onClipPlaybackCompleted() {
        val current = _uiState.value
        val queue = current.activeSequenceQueue
        android.util.Log.d(
            "GloopieAnimFlow",
            "onClipPlaybackCompleted idx=${current.playbackConfig.selectedClipIndex} queue=${queue.map { it.first }} autoFlow=${current.playbackConfig.autoFlowToIdle}",
        )
        if (queue.isNotEmpty()) {
            val (nextIdx, nextLoop) = queue.first()
            _uiState.update { state ->
                state.copy(
                    activeSequenceQueue = queue.drop(1),
                    playbackConfig = state.playbackConfig.copy(
                        selectedClipIndex = nextIdx,
                        loopEnabled = nextLoop,
                        isPlaying = true,
                        manualNormalizedTime = null,
                    ),
                )
            }
            return
        }

        if (current.playbackConfig.autoFlowToIdle || current.prototypeMode == RendererPrototypeMode.PET_WORLD) {
            transitionToIdleCleanly()
        }
    }

    private fun transitionToIdleCleanly() {
        transientReactionJob?.cancel()
        val latest = _uiState.value
        val idleOverrides = latest.clipOverridesByPal[latest.selectedPalId].orEmpty()
        val idleClip = AnimationClipMapper.resolveClipIndexForState(
            clips = latest.discoveredClips,
            targetState = PetActionState.IDLE,
            manualOverrides = idleOverrides,
        ) ?: 0
        scheduleNextAutoRoam(4_200L, 7_800L)
        _uiState.update { st ->
            st.copy(
                currentActionState = PetActionState.IDLE,
                aiActivityLabel = AutonomousAiActivity.IDLE_OBSERVE.label,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                activeCustomParsedAnim = null,
                playbackConfig = st.playbackConfig.copy(
                    selectedClipIndex = idleClip,
                    loopEnabled = true,
                    isPlaying = true,
                    manualNormalizedTime = null,
                    activeCustomAnimationId = null,
                ),
            )
        }
    }

    fun selectAnimationClip(index: Int, overrideLoopDefault: Boolean? = null) {
        transientReactionJob?.cancel()
        navController.cancelPalWalk()
        val clip = _uiState.value.discoveredClips.getOrNull(index) ?: return
        val isIdleClip = clip.name.contains("idle", ignoreCase = true)
        manualClipInspecting = _uiState.value.prototypeMode == RendererPrototypeMode.PET_WORLD && !isIdleClip
        if (!manualClipInspecting) scheduleNextAutoRoam(4_500L, 7_500L)
        _uiState.update { state ->
            state.copy(
                currentActionState = PetActionState.IDLE,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                activeCustomParsedAnim = null,
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = index,
                    loopEnabled = overrideLoopDefault ?: clip.loopByDefault,
                    isPlaying = true,
                    manualNormalizedTime = null,
                    activeCustomAnimationId = null,
                ),
            )
        }
    }

    fun togglePlayPause() {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    isPlaying = !state.playbackConfig.isPlaying,
                    manualNormalizedTime = null,
                )
            )
        }
    }

    fun toggleLoopEnabled() {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    loopEnabled = !state.playbackConfig.loopEnabled,
                )
            )
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    playbackSpeed = speed.coerceIn(0.25f, 2.5f),
                )
            )
        }
    }

    fun setCrossFadeDuration(seconds: Float) {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    crossFadeDurationSec = seconds.coerceIn(0f, 1.0f),
                )
            )
        }
    }

    fun scrubNormalizedTime(normalized: Float?) {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    isPlaying = normalized == null,
                    manualNormalizedTime = normalized?.coerceIn(0f, 1f),
                )
            )
        }
    }

    fun toggleAutoTurntable() {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    autoTurntable = !state.playbackConfig.autoTurntable,
                )
            )
        }
    }

    fun setModelYaw(degrees: Float) {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    modelYawDegrees = degrees,
                )
            )
        }
    }

    fun setModelScaleMultiplier(scale: Float) {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    modelScaleMultiplier = scale.coerceIn(0.4f, 2.5f),
                )
            )
        }
    }

    fun setMorphWeight(index: Int, weight: Float) {
        _uiState.update { state ->
            val targetSize = maxOf(state.diagnostics.morphTargetNames.size, index + 1)
            val updated = MutableList(targetSize) { idx ->
                state.playbackConfig.morphWeights.getOrElse(idx) { 0f }
            }
            updated[index] = weight.coerceIn(0f, 1f)
            state.copy(
                playbackConfig = state.playbackConfig.copy(morphWeights = updated)
            )
        }
    }

    fun resetMorphWeights() {
        _uiState.update { state ->
            state.copy(
                playbackConfig = state.playbackConfig.copy(
                    morphWeights = List(state.diagnostics.morphTargetNames.size) { 0f }
                )
            )
        }
    }

    fun saveClipOverride(stateAction: PetActionState, clipName: String?) {
        val palId = _uiState.value.selectedPalId
        viewModelScope.launch {
            preferencesRepo.saveClipOverride(palId, stateAction, clipName)
            _uiState.update { st ->
                val map = st.clipOverridesByPal.toMutableMap()
                val inner = map[palId]?.toMutableMap() ?: mutableMapOf()
                if (clipName == null) inner.remove(stateAction) else inner[stateAction] = clipName
                map[palId] = inner
                st.copy(clipOverridesByPal = map)
            }
        }
    }

    fun importGlbFromUri(uri: Uri) {
        assetCatalog.importGlbFromUri(uri).onSuccess { newPal ->
            refreshCatalogsAndSnapshots()
            selectPal(newPal.id)
            showStatusToast("Imported ${newPal.displayName}")
        }.onFailure { err ->
            showStatusToast(err.message ?: "Failed to import .glb")
        }
    }

    fun deleteImportedPal(pal: PalAssetOption) {
        if (assetCatalog.deleteImportedPal(pal)) {
            refreshCatalogsAndSnapshots()
            if (_uiState.value.selectedPalId == pal.id) {
                selectPal("pal_gloopie")
            }
            showStatusToast("Removed ${pal.displayName}")
        }
    }

    fun computeNormalizedCropRect(
        settings: CaptureSettings = _uiState.value.captureSettings,
        widthPx: Int = _uiState.value.viewportWidthPx,
        heightPx: Int = _uiState.value.viewportHeightPx,
    ): NormalizedCropRect {
        val targetAspect = settings.aspectPreset.aspectRatio
        if (!settings.showFramingRect || targetAspect == null) {
            return NormalizedCropRect(0f, 0f, 1f, 1f)
        }
        val screenW = widthPx.coerceAtLeast(360).toFloat()
        val screenH = heightPx.coerceAtLeast(640).toFloat()
        val scale = settings.frameScale.coerceIn(0.42f, 0.96f)
        var rectW = screenW * scale
        var rectH = rectW / targetAspect
        if (rectH > screenH * scale) {
            rectH = screenH * scale
            rectW = rectH * targetAspect
        }
        val wFrac = (rectW / screenW).coerceIn(0.18f, 1f)
        val hFrac = (rectH / screenH).coerceIn(0.18f, 1f)
        val halfW = wFrac * 0.5f
        val halfH = hFrac * 0.5f
        val cx = settings.frameCenterX.coerceIn(halfW, 1f - halfW)
        val cy = settings.frameCenterY.coerceIn(halfH, 1f - halfH)
        return NormalizedCropRect(
            left = (cx - halfW).coerceIn(0f, 1f),
            top = (cy - halfH).coerceIn(0f, 1f),
            right = (cx + halfW).coerceIn(0f, 1f),
            bottom = (cy + halfH).coerceIn(0f, 1f),
        )
    }

    fun captureCurrentViewport() {
        val state = _uiState.value
        val pal = state.activePal
        val sampleProvider = activeFrameSampleProvider
        val liveSample = if (state.prototypeMode != RendererPrototypeMode.SCENEVIEW_COMPOSE && sampleProvider != null && pal != null) {
            sampleProvider.invoke()
        } else null

        if (liveSample != null && pal != null) {
            if (state.isRenderingSnapshot) return
            soundManager.playCaptureCue(state.soundMuted)
            val cropRect = computeNormalizedCropRect(state.captureSettings, state.viewportWidthPx, state.viewportHeightPx)
            val timeline = RecordedTimeline(
                pal = pal,
                environment = if (state.prototypeMode == RendererPrototypeMode.FILAMENT_STUDIO) null else state.activeEnvironment,
                timeOfDayMode = state.timeOfDayMode,
                durationSec = 0.5f,
                samples = listOf(liveSample),
                showGrid = state.playbackConfig.showGrid,
                captureSettings = state.captureSettings,
                viewportWidthPx = state.viewportWidthPx,
                viewportHeightPx = state.viewportHeightPx,
                cropRect = cropRect,
            )
            _uiState.update { it.copy(isRenderingSnapshot = true) }
            showStatusToast("Rendering ${state.captureSettings.resolutionPreset.label} ${if (state.captureSettings.transparentBackground) "Transparent PNG" else "Photo"}...")
            viewModelScope.launch {
                val res = captureManager.renderOfflineSnapshot(
                    assetCatalog = assetCatalog,
                    timeline = timeline,
                    prototypeMode = state.prototypeMode,
                    exportToGallery = true,
                )
                res.onSuccess { snapshot ->
                    _uiState.update { st ->
                        st.copy(
                            isRenderingSnapshot = false,
                            snapshots = listOf(snapshot) + st.snapshots,
                        )
                    }
                    showStatusToast("Saved ${state.captureSettings.resolutionPreset.label} Photo: ${snapshot.fileName}")
                }.onFailure { err ->
                    _uiState.update { it.copy(isRenderingSnapshot = false) }
                    showStatusToast("High-res snapshot failed: ${err.message}")
                }
            }
            return
        }

        val surface = activeSurfaceView
        if (surface == null) {
            showStatusToast("3D surface not attached yet")
            return
        }
        val palName = pal?.displayName ?: "Gloopie"
        soundManager.playCaptureCue(state.soundMuted)
        captureManager.captureSurfaceSnapshot(
            surfaceView = surface,
            palName = palName,
            prototypeMode = state.prototypeMode,
        ) { result ->
            result.onSuccess { snapshot ->
                _uiState.update { st ->
                    st.copy(snapshots = listOf(snapshot) + st.snapshots)
                }
                showStatusToast("Saved snapshot: ${snapshot.fileName} (Pictures/GloopiePet)")
            }.onFailure { err ->
                showStatusToast("Snapshot failed: ${err.message}")
            }
        }
    }

    fun deleteSnapshot(snapshot: CapturedSnapshot) {
        if (captureManager.deleteSnapshot(snapshot)) {
            _uiState.update { st ->
                st.copy(snapshots = st.snapshots.filterNot { it.id == snapshot.id })
            }
        }
    }

    fun onRecordFrameSample(sample: RecordedFrameSample) {
        if (!isCapturingTimeline) return
        latestRecordSampleTimeSec = sample.timeSec
        synchronized(recordedTimelineSamples) {
            if (recordedTimelineSamples.size < 3600) {
                recordedTimelineSamples.add(sample)
            }
        }
    }

    fun toggleVideoRecording() {
        val state = _uiState.value
        if (state.isRenderingVideo) {
            showStatusToast("Still finishing offline HD render...")
            return
        }
        if (isCapturingTimeline || captureManager.isRecording()) {
            viewModelScope.launch { finalizeActiveRecording() }
            return
        }

        soundManager.playCaptureCue(state.soundMuted)
        if (state.prototypeMode != RendererPrototypeMode.SCENEVIEW_COMPOSE) {
            // Pass 1 (Zero GPU overhead): record lightweight 60Hz scene telemetry across World & Studio, render 30 FPS HD + audio on Stop!
            synchronized(recordedTimelineSamples) { recordedTimelineSamples.clear() }
            synchronized(recordedAudioCues) { recordedAudioCues.clear() }
            latestRecordSampleTimeSec = 0f
            isCapturingTimeline = true
            recordingTimerJob?.cancel()
            recordingTimerJob = viewModelScope.launch {
                var sec = 0
                while (isCapturingTimeline) {
                    delay(1_000L)
                    if (!isCapturingTimeline) break
                    sec += 1
                    _uiState.update { it.copy(recordingElapsedSec = sec) }
                }
            }
            _uiState.update { it.copy(isRecording = true, recordingElapsedSec = 0) }
            showStatusToast("Capturing full-speed telemetry (renders 30 FPS HD on Stop!)")
            return
        }

        val surface = activeSurfaceView
        if (surface == null) {
            showStatusToast("3D surface not attached yet")
            return
        }
        val palName = state.activePal?.displayName ?: "Gloopie"
        captureManager.startSurfaceRecording(
            surfaceView = surface,
            palName = palName,
            prototypeMode = state.prototypeMode,
            onElapsedSeconds = { sec ->
                _uiState.update { it.copy(recordingElapsedSec = sec) }
            },
            onError = { err ->
                _uiState.update { it.copy(isRecording = false, recordingElapsedSec = 0) }
                showStatusToast("Recording failed: ${err.message}")
            },
        ).onSuccess {
            _uiState.update { it.copy(isRecording = true, recordingElapsedSec = 0) }
            showStatusToast("Recording HUD-free portrait MP4...")
        }.onFailure { err ->
            _uiState.update { it.copy(isRecording = false, recordingElapsedSec = 0) }
            showStatusToast("Could not start recording: ${err.message}")
        }
    }

    private suspend fun finalizeActiveRecording() {
        recordingTimerJob?.cancel()
        if (isCapturingTimeline) {
            isCapturingTimeline = false
            val samples = synchronized(recordedTimelineSamples) { recordedTimelineSamples.toList() }
            val audioCues = synchronized(recordedAudioCues) { recordedAudioCues.toList() }
            val state = _uiState.value
            val pal = state.activePal
            val duration = samples.lastOrNull()?.timeSec ?: state.recordingElapsedSec.toFloat()

            soundManager.playCaptureCue(state.soundMuted)
            if (pal == null || samples.size < 4) {
                _uiState.update { it.copy(isRecording = false, recordingElapsedSec = 0) }
                showStatusToast("Recording too short")
                return
            }

            _uiState.update {
                it.copy(
                    isRecording = false,
                    recordingElapsedSec = 0,
                    isRenderingVideo = true,
                    videoRenderProgress = 0f,
                )
            }
            val timeline = RecordedTimeline(
                pal = pal,
                environment = if (state.prototypeMode == RendererPrototypeMode.FILAMENT_STUDIO) null else state.activeEnvironment,
                timeOfDayMode = state.timeOfDayMode,
                durationSec = duration.coerceAtLeast(0.5f),
                samples = samples,
                audioCues = audioCues,
                showGrid = state.playbackConfig.showGrid,
                captureSettings = state.captureSettings,
                viewportWidthPx = state.viewportWidthPx,
                viewportHeightPx = state.viewportHeightPx,
                cropRect = computeNormalizedCropRect(state.captureSettings, state.viewportWidthPx, state.viewportHeightPx),
            )
            val result = captureManager.renderOfflineTimelineToMp4(
                assetCatalog = assetCatalog,
                timeline = timeline,
                prototypeMode = state.prototypeMode,
                onProgress = { prog ->
                    _uiState.update { it.copy(videoRenderProgress = prog) }
                },
            )
            result.onSuccess { clip ->
                _uiState.update { st ->
                    st.copy(
                        isRenderingVideo = false,
                        videoRenderProgress = 0f,
                        recordedClips = listOf(clip) + st.recordedClips,
                    )
                }
                val kindMsg = if (clip.isTransparentWebp) "Transparent WebP" else "${state.captureSettings.resolutionPreset.label} 30 FPS MP4"
                showStatusToast("Saved $kindMsg (${clip.durationSec}s): ${clip.fileName}")
            }.onFailure { err ->
                _uiState.update { it.copy(isRenderingVideo = false, videoRenderProgress = 0f) }
                showStatusToast("Offline render failed: ${err.message}")
            }
            return
        }

        val result = withContext(Dispatchers.IO) {
            captureManager.stopSurfaceRecording(exportToGallery = true)
        }
        soundManager.playCaptureCue(_uiState.value.soundMuted)
        result.onSuccess { clip ->
            _uiState.update { st ->
                st.copy(
                    isRecording = false,
                    recordingElapsedSec = 0,
                    recordedClips = listOf(clip) + st.recordedClips,
                )
            }
            showStatusToast("Saved MP4 (${clip.durationSec}s): ${clip.fileName} (Movies/GloopiePet)")
        }.onFailure { err ->
            _uiState.update { it.copy(isRecording = false, recordingElapsedSec = 0) }
            showStatusToast("Recording stopped: ${err.message}")
        }
    }

    fun deleteRecordedClip(clip: RecordedClip) {
        if (captureManager.deleteRecording(clip)) {
            _uiState.update { st ->
                st.copy(recordedClips = st.recordedClips.filterNot { it.id == clip.id })
            }
        }
    }

    fun openSheet(sheet: ActiveModalSheet?) {
        _uiState.update { it.copy(activeModalSheet = sheet) }
    }

    fun toggleCleanHud() {
        _uiState.update { it.copy(hideHudForCleanView = !it.hideHudForCleanView) }
    }

    // --- Capture Framing, Resolution & Visual Quality Controls ---

    fun toggleFramingRect() {
        _uiState.update { st ->
            val nextShow = !st.captureSettings.showFramingRect
            val nextAspect = if (nextShow && st.captureSettings.aspectPreset == FramingAspectPreset.FULL_SCREEN) {
                FramingAspectPreset.PORTRAIT_9_16
            } else {
                st.captureSettings.aspectPreset
            }
            st.copy(
                captureSettings = st.captureSettings.copy(
                    showFramingRect = nextShow,
                    adjustFramingRect = nextShow,
                    aspectPreset = nextAspect,
                )
            )
        }
    }

    fun toggleAdjustFramingRect() {
        _uiState.update { st ->
            st.copy(
                captureSettings = st.captureSettings.copy(
                    adjustFramingRect = !st.captureSettings.adjustFramingRect
                )
            )
        }
    }

    fun setFramingAspectPreset(preset: FramingAspectPreset) {
        _uiState.update { st ->
            st.copy(
                captureSettings = st.captureSettings.copy(
                    aspectPreset = preset,
                    showFramingRect = preset != FramingAspectPreset.FULL_SCREEN,
                    adjustFramingRect = preset != FramingAspectPreset.FULL_SCREEN,
                    frameCenterX = 0.5f,
                    frameCenterY = 0.46f,
                )
            )
        }
    }

    fun moveFramingRectBy(normDx: Float, normDy: Float) {
        _uiState.update { st ->
            val cur = st.captureSettings
            st.copy(
                captureSettings = cur.copy(
                    frameCenterX = (cur.frameCenterX + normDx).coerceIn(0.15f, 0.85f),
                    frameCenterY = (cur.frameCenterY + normDy).coerceIn(0.15f, 0.85f),
                )
            )
        }
    }

    fun setFramingRectScale(scale: Float) {
        _uiState.update { st ->
            st.copy(
                captureSettings = st.captureSettings.copy(
                    frameScale = scale.coerceIn(0.42f, 0.96f)
                )
            )
        }
    }

    fun setCaptureResolution(preset: CaptureResolutionPreset) {
        _uiState.update { st ->
            st.copy(captureSettings = st.captureSettings.copy(resolutionPreset = preset))
        }
    }

    fun toggleTransparentBackground() {
        _uiState.update { st ->
            val next = !st.captureSettings.transparentBackground
            st.copy(captureSettings = st.captureSettings.copy(transparentBackground = next))
        }
        val on = _uiState.value.captureSettings.transparentBackground
        showStatusToast(
            if (on) "Transparent BG ON: Photos = Alpha PNG • Video = Animated WebP" else "Transparent BG OFF: Normal MP4 & Photos",
        )
    }

    fun toggleStudioRimLight() {
        _uiState.update { st ->
            st.copy(captureSettings = st.captureSettings.copy(studioRimLight = !st.captureSettings.studioRimLight))
        }
    }

    fun toggleDepthOfField() {
        _uiState.update { st ->
            st.copy(captureSettings = st.captureSettings.copy(depthOfFieldEnabled = !st.captureSettings.depthOfFieldEnabled))
        }
    }

    // --- Autonomous Pet AI & Head Look-At Toggles ---

    fun toggleAutonomousAi() {
        val next = !_uiState.value.autonomousAiEnabled
        _uiState.update { it.copy(autonomousAiEnabled = next) }
        showStatusToast(if (next) "Autonomous Needs AI ON" else "Autonomous AI Paused")
    }

    fun toggleFollowVisitor() {
        val next = !_uiState.value.followVisitorEnabled
        _uiState.update { it.copy(followVisitorEnabled = next) }
        showStatusToast(if (next) "Follow Me ON (1P/3P)" else "Follow Me OFF")
    }

    fun toggleHeadLookAt() {
        val next = !_uiState.value.headLookEnabled
        _uiState.update { it.copy(headLookEnabled = next) }
    }

    // --- In-App Pose Mode & Blender Custom Poses / Animations ---

    fun refreshCustomPosesAndAnimations() {
        viewModelScope.launch(Dispatchers.IO) {
            val loadedPoses = mutableListOf<CustomPoseEntry>()
            val loadedAnims = mutableListOf<CustomAnimationEntry>()
            parsedCustomAnimCache.clear()

            for (assetPath in assetCatalog.listBundledCustomPoseFiles()) {
                runCatching {
                    val buf = assetCatalog.readAssetBytes(assetPath)
                    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                    val fileName = assetPath.substringAfterLast('/')
                    val pose = if (fileName.endsWith(".json", ignoreCase = true)) {
                        PoseAndGlbParser.deserializePoseFromJson(bytes.decodeToString())
                    } else {
                        PoseAndGlbParser.parseStaticPoseFromGlb(
                            bytes = bytes,
                            id = "bundled_pose_$fileName",
                            name = fileName.substringBeforeLast('.').replace('_', ' '),
                            category = PoseSourceCategory.CUSTOM_BLENDER,
                        ).getOrNull()
                    }
                    if (pose != null) loadedPoses.add(pose)
                }
            }
            for (file in assetCatalog.listLocalCustomPoseFiles()) {
                PoseAndGlbParser.loadPoseFromFile(file)?.let { loadedPoses.add(it) }
            }

            for (assetPath in assetCatalog.listBundledCustomAnimationFiles()) {
                runCatching {
                    val buf = assetCatalog.readAssetBytes(assetPath)
                    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                    val fileName = assetPath.substringAfterLast('/')
                    val parsed = PoseAndGlbParser.parseCustomAnimationsFromBytes(bytes, fileName.substringBeforeLast('.'))
                    val entries = PoseAndGlbParser.toCustomAnimationEntries(parsed, "b_$fileName", assetPath, null)
                    entries.forEachIndexed { i, entry ->
                        loadedAnims.add(entry)
                        parsedCustomAnimCache[entry.id] = parsed[i]
                    }
                }
            }
            for (file in assetCatalog.listLocalCustomAnimationFiles()) {
                runCatching {
                    val bytes = file.readBytes()
                    val parsed = PoseAndGlbParser.parseCustomAnimationsFromBytes(bytes, file.nameWithoutExtension)
                    val entries = PoseAndGlbParser.toCustomAnimationEntries(parsed, "l_${file.nameWithoutExtension}", null, file.absolutePath)
                    entries.forEachIndexed { i, entry ->
                        loadedAnims.add(entry)
                        parsedCustomAnimCache[entry.id] = parsed[i]
                    }
                }
            }

            _uiState.update { st ->
                st.copy(
                    customPoses = loadedPoses,
                    customAnimations = loadedAnims,
                )
            }
        }
    }

    fun togglePoseMode() {
        _uiState.update { st ->
            val entering = !st.playbackConfig.poseModeEnabled
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    poseModeEnabled = entering,
                    isPlaying = if (entering) false else st.playbackConfig.isPlaying,
                )
            )
        }
    }

    fun togglePoseDragToRotate() {
        _uiState.update { st ->
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    poseDragToRotate = !st.playbackConfig.poseDragToRotate
                )
            )
        }
    }

    fun updateActivePoseGizmoPos(normPos: Pair<Float, Float>?) {
        if (_uiState.value.activePoseGizmoNormPos != normPos) {
            _uiState.update { it.copy(activePoseGizmoNormPos = normPos) }
        }
    }

    fun selectPoseBoneGroup(group: PoseBoneGroup) {
        _uiState.update { st ->
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    poseModeEnabled = true,
                    selectedBoneGroup = group,
                )
            )
        }
    }

    fun selectSingleBoneByTap(boneName: String) {
        val group = PoseAndGlbParser.groupForBoneName(boneName)
        _uiState.update { st ->
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    poseModeEnabled = true,
                    selectedBoneGroup = group,
                    selectedSingleBoneName = boneName,
                )
            )
        }
        showStatusToast("Selected: $boneName (${group.label})")
    }

    fun getCurrentBoneGroupEuler(): FloatArray {
        val cfg = _uiState.value.playbackConfig
        val bones = if (cfg.selectedBoneGroup == PoseBoneGroup.SINGLE_BONE) {
            listOf(cfg.selectedSingleBoneName)
        } else {
            cfg.selectedBoneGroup.boneNames
        }
        if (bones.isEmpty()) return floatArrayOf(0f, 0f, 0f)
        var p = 0f; var y = 0f; var r = 0f
        var found3 = false
        for (b in bones) {
            val v = cfg.boneRotationsDeg[b]
            if (v != null && v.size == 3) {
                p += v[0]; y += v[1]; r += v[2]
                found3 = true
            }
        }
        return if (found3) floatArrayOf(p, y, r) else floatArrayOf(0f, 0f, 0f)
    }

    fun setBoneGroupRotation(pitchDeg: Float, yawDeg: Float, rollDeg: Float) {
        val cfg = _uiState.value.playbackConfig
        val bones = if (cfg.selectedBoneGroup == PoseBoneGroup.SINGLE_BONE) {
            listOf(cfg.selectedSingleBoneName)
        } else {
            cfg.selectedBoneGroup.boneNames
        }
        if (bones.isEmpty()) return
        val updatedMap = cfg.boneRotationsDeg.toMutableMap()
        val n = bones.size
        bones.forEachIndexed { idx, bone ->
            val weight = when (cfg.selectedBoneGroup) {
                PoseBoneGroup.HEAD_NECK -> if (idx == 0) 0.60f else 0.40f
                else -> 1f / n.toFloat()
            }
            val bp = (pitchDeg * weight).coerceIn(-120f, 120f)
            val by = (yawDeg * weight).coerceIn(-120f, 120f)
            val br = (rollDeg * weight).coerceIn(-120f, 120f)
            if (abs(bp) < 0.1f && abs(by) < 0.1f && abs(br) < 0.1f) {
                updatedMap.remove(bone)
            } else {
                updatedMap[bone] = floatArrayOf(bp, by, br)
            }
        }
        _uiState.update { st ->
            st.copy(playbackConfig = st.playbackConfig.copy(boneRotationsDeg = updatedMap, activePoseId = null))
        }
    }

    fun nudgeBoneDragDelta(pitchDeltaDeg: Float, yawDeltaDeg: Float) {
        val cur = getCurrentBoneGroupEuler()
        setBoneGroupRotation(
            pitchDeg = (cur[0] + pitchDeltaDeg).coerceIn(-115f, 115f),
            yawDeg = (cur[1] + yawDeltaDeg).coerceIn(-115f, 115f),
            rollDeg = cur[2],
        )
    }

    fun applyTentacleCurlPreset(preset: TentacleCurlPreset) {
        val presetMap = PoseAndGlbParser.buildTentaclePresetRotations(preset)
        val cur = _uiState.value.playbackConfig.boneRotationsDeg.toMutableMap()
        if (preset == TentacleCurlPreset.RESET) {
            cur.clear()
        } else {
            // Clear old tentacle bones before applying fresh tentacle curl preset
            listOf(
                PoseBoneGroup.TENTACLE_A,
                PoseBoneGroup.TENTACLE_B_L,
                PoseBoneGroup.TENTACLE_B_R,
                PoseBoneGroup.TENTACLE_C_L,
                PoseBoneGroup.TENTACLE_C_R,
                PoseBoneGroup.TENTACLE_D,
            ).flatMap { it.boneNames }.forEach { cur.remove(it) }
            cur.putAll(presetMap)
        }
        _uiState.update { st ->
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    poseModeEnabled = true,
                    boneRotationsDeg = cur,
                    activePoseId = null,
                )
            )
        }
        showStatusToast("Applied pose preset: ${preset.label}")
    }

    fun resetCurrentPose() {
        _uiState.update { st ->
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    boneRotationsDeg = emptyMap(),
                    activePoseId = null,
                )
            )
        }
        showStatusToast("Pose reset to base clip")
    }

    fun mirrorLeftRightPose() {
        val cur = _uiState.value.playbackConfig.boneRotationsDeg
        val next = LinkedHashMap<String, FloatArray>(cur.size)
        for ((bone, arr) in cur) {
            val swapped = when {
                bone.endsWith("_l") -> bone.removeSuffix("_l") + "_r"
                bone.endsWith("_r") -> bone.removeSuffix("_r") + "_l"
                else -> bone
            }
            next[swapped] = if (arr.size == 3) {
                floatArrayOf(arr[0], -arr[1], -arr[2])
            } else {
                arr.copyOf()
            }
        }
        _uiState.update { st ->
            st.copy(playbackConfig = st.playbackConfig.copy(boneRotationsDeg = next))
        }
    }

    fun saveCurrentPose(rawName: String) {
        val name = rawName.trim().ifBlank {
            "Pose_${(_uiState.value.customPoses.size + 1)}"
        }
        val safeId = "pose_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}"
        val st = _uiState.value
        val pose = CustomPoseEntry(
            id = safeId,
            name = name,
            category = PoseSourceCategory.CUSTOM_IN_APP,
            boneRotationsDeg = st.playbackConfig.boneRotationsDeg.mapValues { (_, v) -> v.copyOf() },
            eyeExpression = st.playbackConfig.eyeExpression.takeIf { it != PalEyeExpression.AUTO },
        )
        viewModelScope.launch(Dispatchers.IO) {
            val json = PoseAndGlbParser.serializePoseToJson(pose)
            File(assetCatalog.customPosesDir, "$safeId.json").writeText(json)
            refreshCustomPosesAndAnimations()
            _uiState.update { cur ->
                cur.copy(playbackConfig = cur.playbackConfig.copy(activePoseId = safeId))
            }
            showStatusToast("Saved custom pose: $name")
        }
    }

    fun applySavedPose(pose: CustomPoseEntry) {
        _uiState.update { st ->
            st.copy(
                playbackConfig = st.playbackConfig.copy(
                    poseModeEnabled = true,
                    isPlaying = false,
                    boneRotationsDeg = pose.boneRotationsDeg.mapValues { (_, v) -> v.copyOf() },
                    eyeExpression = pose.eyeExpression ?: st.playbackConfig.eyeExpression,
                    activePoseId = pose.id,
                )
            )
        }
        showStatusToast("Applied pose: ${pose.name}")
    }

    fun deleteCustomPose(pose: CustomPoseEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            assetCatalog.listLocalCustomPoseFiles()
                .filter { it.nameWithoutExtension == pose.id || it.name.contains(pose.name.replace(' ', '_')) }
                .forEach { it.delete() }
            refreshCustomPosesAndAnimations()
            showStatusToast("Deleted pose ${pose.name}")
        }
    }

    fun importCustomPoseGlb(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            assetCatalog.importCustomGlbToFolder(uri, assetCatalog.customPosesDir).onSuccess { file ->
                val parsed = PoseAndGlbParser.loadPoseFromFile(file)
                refreshCustomPosesAndAnimations()
                if (parsed != null) {
                    applySavedPose(parsed)
                } else {
                    showStatusToast("Imported ${file.name} (no named bone rotations detected)")
                }
            }.onFailure { err ->
                showStatusToast(err.message ?: "Failed to import pose GLB")
            }
        }
    }

    fun importCustomAnimationGlb(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            assetCatalog.importCustomGlbToFolder(uri, assetCatalog.customAnimationsDir).onSuccess { file ->
                val bytes = file.readBytes()
                val parsed = PoseAndGlbParser.parseCustomAnimationsFromBytes(bytes, file.nameWithoutExtension)
                refreshCustomPosesAndAnimations()
                if (parsed.isNotEmpty()) {
                    val firstId = "custom_l_${file.nameWithoutExtension}_0_${parsed.first().name}"
                    parsedCustomAnimCache[firstId] = parsed.first()
                    _uiState.update { st ->
                        st.copy(
                            activeCustomParsedAnim = parsed.first(),
                            playbackConfig = st.playbackConfig.copy(
                                activeCustomAnimationId = firstId,
                                poseModeEnabled = false,
                                isPlaying = true,
                                loopEnabled = true,
                            ),
                        )
                    }
                    showStatusToast("Loaded custom animation: ${parsed.first().name}")
                } else {
                    showStatusToast("Saved ${file.name} (no skeletal animation channels found)")
                }
            }.onFailure { err ->
                showStatusToast(err.message ?: "Failed to import custom animation GLB")
            }
        }
    }

    fun selectCustomAnimation(entry: CustomAnimationEntry?) {
        if (entry == null) {
            _uiState.update { st ->
                st.copy(
                    activeCustomParsedAnim = null,
                    playbackConfig = st.playbackConfig.copy(activeCustomAnimationId = null),
                )
            }
            return
        }
        val parsed = parsedCustomAnimCache[entry.id]
        if (parsed != null) {
            _uiState.update { st ->
                st.copy(
                    activeCustomParsedAnim = parsed,
                    playbackConfig = st.playbackConfig.copy(
                        activeCustomAnimationId = entry.id,
                        poseModeEnabled = false,
                        isPlaying = true,
                        loopEnabled = true,
                        manualNormalizedTime = null,
                    ),
                )
            }
            showStatusToast("Playing Custom Anim: ${entry.name}")
        }
    }

    fun dismissToast() {
        _uiState.update { it.copy(statusToast = null) }
    }

    private fun showReactionBanner(text: String) {
        reactionBannerJob?.cancel()
        reactionBannerJob = viewModelScope.launch {
            delay(2_800L)
            _uiState.update { it.copy(reactionBanner = null) }
        }
    }

    private fun showStatusToast(text: String) {
        statusToastJob?.cancel()
        _uiState.update { it.copy(statusToast = text) }
        statusToastJob = viewModelScope.launch {
            delay(3_200L)
            _uiState.update { it.copy(statusToast = null) }
        }
    }
}
