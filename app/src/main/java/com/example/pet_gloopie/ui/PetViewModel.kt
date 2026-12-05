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
import com.example.pet_gloopie.model.CapturedSnapshot
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.RecordedClip
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TimeOfDayMode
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
        captureManager.cancelRecordingSilently()
        soundManager.release()
        super.onCleared()
    }

    private fun restorePersistedState() {
        viewModelScope.launch {
            val saved: PersistedAppState = preferencesRepo.appStateFlow.first()
            val now = System.currentTimeMillis()
            val syncedStats = PetGameEngine.applyElapsedTime(saved.petStats, now)
            preferencesRepo.savePetStats(syncedStats)

            val initialAction = if (syncedStats.isSleeping) PetActionState.SLEEP else PetActionState.IDLE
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
                state.copy(
                    selectedPalId = validPalId,
                    selectedEnvironmentId = validEnvId,
                    prototypeMode = saved.prototypeMode,
                    shaderMode = saved.shaderMode,
                    timeOfDayMode = saved.timeOfDayMode,
                    soundMuted = saved.soundMuted,
                    lightingProfile = PetGameEngine.resolveLighting(saved.timeOfDayMode),
                    petStats = syncedStats,
                    currentActionState = initialAction,
                    clipOverridesByPal = saved.clipOverridesByPal,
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
        _uiState.update { state ->
            state.copy(
                selectedPalId = palId,
                activePropAssetPath = null,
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
        if (captureManager.isRecording()) {
            viewModelScope.launch {
                finalizeActiveRecording()
                _uiState.update { it.copy(prototypeMode = mode) }
                preferencesRepo.savePrototypeMode(mode)
            }
        } else {
            _uiState.update { it.copy(prototypeMode = mode) }
            viewModelScope.launch { preferencesRepo.savePrototypeMode(mode) }
        }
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
     * Triggers a virtual-pet care interaction in Pet World mode (or from tapping Gloopie in 3D).
     */
    fun triggerPetInteraction(interaction: PetInteraction) {
        val now = System.currentTimeMillis()
        val current = _uiState.value
        val result = PetGameEngine.performInteraction(
            currentStats = current.petStats,
            interaction = interaction,
            nowEpochMs = now,
        )

        val overrides = current.clipOverridesByPal[current.selectedPalId].orEmpty()
        val resolvedClip = AnimationClipMapper.resolveClipIndexForState(
            clips = current.discoveredClips,
            targetState = result.triggeredAction,
            manualOverrides = overrides,
        ) ?: current.playbackConfig.selectedClipIndex

        val logEntry = "${interaction.label}: ${result.reactionBubble}"
        soundManager.playInteraction(interaction, current.soundMuted)
        if (result.leveledUp) {
            viewModelScope.launch {
                delay(320L)
                soundManager.playLevelUp(_uiState.value.soundMuted)
            }
        }
        _uiState.update { state ->
            state.copy(
                petStats = result.updatedStats,
                currentActionState = result.triggeredAction,
                activePropAssetPath = interaction.propAssetPath,
                reactionBanner = result.reactionBubble,
                interactionLog = (listOf(logEntry) + state.interactionLog).take(16),
                playbackConfig = state.playbackConfig.copy(
                    selectedClipIndex = resolvedClip,
                    isPlaying = true,
                    loopEnabled = result.triggeredAction.shouldLoopInGame,
                    manualNormalizedTime = null,
                ),
            )
        }

        viewModelScope.launch { preferencesRepo.savePetStats(result.updatedStats) }

        showReactionBanner(result.reactionBubble)

        // Schedule smooth return to idle (unless sleeping) after reaction duration finishes
        transientReactionJob?.cancel()
        if (!result.updatedStats.isSleeping) {
            transientReactionJob = viewModelScope.launch {
                delay((result.actionDurationSec * 1000L).toLong())
                val latest = _uiState.value
                val idleState = PetGameEngine.chooseIdleBehavior(latest.petStats)
                val idleOverrides = latest.clipOverridesByPal[latest.selectedPalId].orEmpty()
                val idleClip = AnimationClipMapper.resolveClipIndexForState(
                    clips = latest.discoveredClips,
                    targetState = idleState,
                    manualOverrides = idleOverrides,
                ) ?: 0
                _uiState.update { st ->
                    st.copy(
                        currentActionState = idleState,
                        activePropAssetPath = null,
                        playbackConfig = st.playbackConfig.copy(
                            selectedClipIndex = idleClip,
                            loopEnabled = true,
                            isPlaying = true,
                            manualNormalizedTime = null,
                        ),
                    )
                }
            }
        }
    }

    fun selectAnimationClip(index: Int, overrideLoopDefault: Boolean? = null) {
        transientReactionJob?.cancel()
        val clip = _uiState.value.discoveredClips.getOrNull(index) ?: return
        _uiState.update { state ->
            state.copy(
                activePropAssetPath = null,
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

    fun toggleVideoRecording() {
        if (captureManager.isRecording()) {
            viewModelScope.launch { finalizeActiveRecording() }
            return
        }
        val surface = activeSurfaceView
        if (surface == null) {
            showStatusToast("3D surface not attached yet")
            return
        }
        val state = _uiState.value
        val palName = state.activePal?.displayName ?: "Gloopie"
        soundManager.playCaptureCue(state.soundMuted)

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
