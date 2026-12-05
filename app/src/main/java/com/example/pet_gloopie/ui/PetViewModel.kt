package com.example.pet_gloopie.ui

import android.app.Application
import android.net.Uri
import android.view.SurfaceView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_gloopie.animation.AnimationClipMapper
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.audio.SoundAndHapticsManager
import com.example.pet_gloopie.capture.ViewportCaptureManager
import com.example.pet_gloopie.data.PersistedAppState
import com.example.pet_gloopie.data.PetPreferencesRepository
import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.AnimationClipInfo
import com.example.pet_gloopie.model.AnimationSequencePreset
import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.CapturedSnapshot
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.RecordedClip
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.RecordedTimeline
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TimeOfDayMode
import com.example.pet_gloopie.model.WorldStation
import com.example.pet_gloopie.render.WorldNavigationController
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
    val cameraResetNonce: Int = 0,
    val activeSequenceQueue: List<Pair<Int, Boolean>> = emptyList(),
    val statusToast: String? = null,
    val interactionLog: List<String> = emptyList(),
    val activeModalSheet: ActiveModalSheet? = null,
    val hideHudForCleanView: Boolean = false,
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
    private var transientReactionJob: Job? = null
    private var reactionBannerJob: Job? = null
    private var statusToastJob: Job? = null
    private var recordingTimerJob: Job? = null
    private val recordedTimelineSamples = mutableListOf<RecordedFrameSample>()
    private var isCapturingTimeline = false

    init {
        refreshCatalogsAndSnapshots()
        restorePersistedState()
        startPetSimulationTicker()
    }

    fun registerActiveSurface(surfaceView: SurfaceView?) {
        activeSurfaceView = surfaceView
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
                    playbackConfig = state.playbackConfig.copy(
                        selectedClipIndex = idleIdx,
                        eyeExpression = if (saved.prototypeMode == RendererPrototypeMode.PET_WORLD) {
                            PalEyeExpression.AUTO
                        } else {
                            state.playbackConfig.eyeExpression
                        },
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

    fun selectPal(palId: String) {
        if (_uiState.value.selectedPalId == palId) return
        transientReactionJob?.cancel()
        navController.cancelPalWalk()
        navController.palX = 0f
        navController.palZ = 0f
        navController.palYawDeg = 0f
        _uiState.update { state ->
            state.copy(
                selectedPalId = palId,
                currentActionState = PetActionState.IDLE,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                discoveredClips = emptyList(),
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = 0,
                    manualNormalizedTime = null,
                    isPlaying = true,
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
            _uiState.update { state ->
                val resetEyes = if (mode == RendererPrototypeMode.PET_WORLD) {
                    PalEyeExpression.AUTO
                } else {
                    state.playbackConfig.eyeExpression
                }
                state.copy(
                    prototypeMode = mode,
                    playbackConfig = state.playbackConfig.copy(eyeExpression = resetEyes),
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
        if (mode != CameraNavMode.ORBIT && kotlin.math.hypot(navController.playerX - navController.palX, navController.playerZ - navController.palZ) < 1.2f) {
            navController.resetVisitorPosition()
        }
        _uiState.update { it.copy(cameraNavMode = mode) }
        showStatusToast(
            when (mode) {
                CameraNavMode.ORBIT -> "Orbit & Pan camera (drag/pinch)"
                CameraNavMode.FIRST_PERSON -> "1P POV: Left pad to walk, drag to look, tap Gloopie/spots!"
                CameraNavMode.THIRD_PERSON -> "3P Buddy: Walk around the island with your gray companion!"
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
        handleEmptyGroundTap(0f, 0f)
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
        navController.walkPalToPoint(station.worldX, station.worldZ) {
            triggerPetInteraction(station.interaction, keepPosition = true)
        }
    }

    /**
     * Walks Gloopie calmly to a tapped spot on the island floor and stops cleanly in `Idle`
     * (never wandering in endless circles).
     */
    fun handleEmptyGroundTap(hitX: Float, hitZ: Float) {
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

    /**
     * Triggers an interactive toy, prop, emote, or multi-stage skill in Pet World.
     * Supports chained animation sequences (e.g. InkJet Start -> Loop -> End) that flow
     * naturally back to Idle instead of freezing mid-action.
     */
    fun triggerPetInteraction(
        interaction: PetInteraction,
        keepPosition: Boolean = false,
    ) {
        transientReactionJob?.cancel()
        if (!keepPosition) {
            navController.cancelPalWalk()
        }

        val current = _uiState.value
        val clips = current.discoveredClips
        val overrides = current.clipOverridesByPal[current.selectedPalId].orEmpty()
        val resolvedClip = when (interaction) {
            PetInteraction.BONK -> clips.indexOfFirst { it.name.contains("_Hit", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, interaction.targetActionState, overrides)
            PetInteraction.INKJET -> clips.indexOfFirst { it.name.contains("InkJet_Start", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.SPLASH, overrides)
            PetInteraction.JUMP -> clips.indexOfFirst { it.name.contains("JumpStart", ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: AnimationClipMapper.resolveClipIndexForState(clips, PetActionState.PLAY, overrides)
            else -> AnimationClipMapper.resolveClipIndexForState(clips, interaction.targetActionState, overrides)
        } ?: current.playbackConfig.selectedClipIndex

        // Build seamless sequence queue for multi-stage animations or bonk recovery
        val chainQueue: List<Pair<Int, Boolean>> = when (interaction) {
            PetInteraction.INKJET -> buildChainSteps(clips, listOf("InkJet_Loop", "InkJet_End"))
            PetInteraction.JUMP -> buildChainSteps(clips, listOf("JumpLoop", "JumpEnd"))
            PetInteraction.BONK -> buildChainSteps(clips, listOf("GetUp_FrontDown"))
            else -> emptyList()
        }

        val clipObj = clips.getOrNull(resolvedClip)
        val banner = when (interaction) {
            PetInteraction.PET -> "Happy squishes!"
            PetInteraction.FEED -> "Nom nom! Pal Berry"
            PetInteraction.CAKE -> "Delicious Cake Treat!"
            PetInteraction.PLAY -> "Pal Sphere Bounce!"
            PetInteraction.NAP -> if (current.currentActionState == PetActionState.SLEEP) "Woke up refreshed!" else "Cozy Cushion Nap..."
            PetInteraction.BED -> "Cozy Straw Bed Rest..."
            PetInteraction.WAVE -> "Gloopie waves hello!"
            PetInteraction.SPLASH -> "Sparkling Water Splash!"
            PetInteraction.INKJET -> "InkJet Burst Combo!"
            PetInteraction.JUMP -> "Bouncy Hop & Land!"
            PetInteraction.BONK -> "Boop! Back up again!"
        }

        val effectiveInteraction = if (interaction == PetInteraction.NAP && current.currentActionState == PetActionState.SLEEP) {
            PetInteraction.WAVE
        } else {
            interaction
        }

        val cueKey = when (effectiveInteraction) {
            PetInteraction.CAKE -> "cake"
            PetInteraction.BED -> "bed"
            PetInteraction.INKJET -> "inkjet"
            PetInteraction.JUMP -> "jump"
            PetInteraction.BONK -> "bonk"
            PetInteraction.FEED -> "eat"
            else -> effectiveInteraction.name.lowercase()
        }
        soundManager.playInteractionKey(cueKey, current.soundMuted, lightHaptic = effectiveInteraction == PetInteraction.WAVE)

        val logEntry = "${effectiveInteraction.label}: $banner"
        val isSleepingAction = effectiveInteraction.targetActionState == PetActionState.SLEEP
        val loopClip = isSleepingAction || (chainQueue.isEmpty() && effectiveInteraction.targetActionState.shouldLoopInGame)
        android.util.Log.d(
            "GloopieAnimFlow",
            "Interaction=${effectiveInteraction.name} clipIdx=$resolvedClip (${clipObj?.name}) loop=$loopClip chain=${chainQueue.map { it.first }}",
        )

        _uiState.update { state ->
            state.copy(
                currentActionState = effectiveInteraction.targetActionState,
                activePropAssetPath = effectiveInteraction.propAssetPath,
                activeSequenceQueue = chainQueue,
                reactionBanner = banner,
                interactionLog = (listOf(logEntry) + state.interactionLog).take(16),
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = resolvedClip,
                    isPlaying = true,
                    loopEnabled = loopClip,
                    manualNormalizedTime = null,
                ),
            )
        }
        showReactionBanner(banner)

        // Timed return to Idle for looping toy actions (eat/play prop showcase), while non-loop
        // clips also flow automatically on completion via onClipPlaybackCompleted().
        if (!isSleepingAction && chainQueue.isEmpty()) {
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

        if (current.playbackConfig.autoFlowToIdle) {
            transitionToIdleCleanly()
        }
    }

    private fun transitionToIdleCleanly() {
        val latest = _uiState.value
        val idleOverrides = latest.clipOverridesByPal[latest.selectedPalId].orEmpty()
        val idleClip = AnimationClipMapper.resolveClipIndexForState(
            clips = latest.discoveredClips,
            targetState = PetActionState.IDLE,
            manualOverrides = idleOverrides,
        ) ?: 0
        _uiState.update { st ->
            st.copy(
                currentActionState = PetActionState.IDLE,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                playbackConfig = st.playbackConfig.copy(
                    selectedClipIndex = idleClip,
                    loopEnabled = true,
                    isPlaying = true,
                    manualNormalizedTime = null,
                ),
            )
        }
    }

    fun selectAnimationClip(index: Int, overrideLoopDefault: Boolean? = null) {
        transientReactionJob?.cancel()
        navController.cancelPalWalk()
        val clip = _uiState.value.discoveredClips.getOrNull(index) ?: return
        _uiState.update { state ->
            state.copy(
                currentActionState = PetActionState.IDLE,
                activePropAssetPath = null,
                activeSequenceQueue = emptyList(),
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = index,
                    loopEnabled = overrideLoopDefault ?: clip.loopByDefault,
                    isPlaying = true,
                    manualNormalizedTime = null,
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

    fun captureCurrentViewport() {
        val surface = activeSurfaceView
        if (surface == null) {
            showStatusToast("3D surface not attached yet")
            return
        }
        val state = _uiState.value
        val palName = state.activePal?.displayName ?: "Gloopie"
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
        if (state.prototypeMode == RendererPrototypeMode.PET_WORLD) {
            // Pass 1 (Zero GPU overhead): record lightweight 60Hz scene telemetry, render on Stop!
            synchronized(recordedTimelineSamples) { recordedTimelineSamples.clear() }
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
                environment = state.activeEnvironment,
                timeOfDayMode = state.timeOfDayMode,
                durationSec = duration.coerceAtLeast(0.5f),
                samples = samples,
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
                showStatusToast("Saved 30 FPS HD Video (${clip.durationSec}s): ${clip.fileName}")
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
