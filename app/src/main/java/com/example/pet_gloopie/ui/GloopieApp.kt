package com.example.pet_gloopie.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsVolleyball
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pet_gloopie.model.AnimationSequencePreset
import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TimeOfDayMode
import com.example.pet_gloopie.render.FilamentStudioViewport
import com.example.pet_gloopie.render.PetWorldFilamentViewport
import com.example.pet_gloopie.render.SceneViewViewport
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Root portrait Jetpack Compose application shell hosting all three selectable 3D prototype
 * engines over a unified pet HUD, studio viewer inspector, and snapshot capture pipeline.
 */
@Composable
fun GloopieApp(
    viewModel: PetViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importGlbFromUri(uri)
        }
    }

    val skyTop = Color(state.lightingProfile.skyTopColorHex)
    val skyBottom = Color(state.lightingProfile.skyBottomColorHex)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(skyTop, skyBottom))),
    ) {
        // 1. Active 3D Prototype Engine Viewport (full-bleed portrait stage)
        when (state.prototypeMode) {
            RendererPrototypeMode.PET_WORLD -> {
                PetWorldFilamentViewport(
                    modifier = Modifier.fillMaxSize(),
                    pal = state.activePal,
                    environment = state.activeEnvironment,
                    activePropAssetPath = state.activePropAssetPath,
                    actionState = state.currentActionState,
                    playbackConfig = state.playbackConfig,
                    shaderMode = ShaderVisualMode.PBR_NATIVE,
                    lightingProfile = state.lightingProfile,
                    navController = viewModel.navController,
                    cameraNavMode = state.cameraNavMode,
                    isTimelineRecording = state.isRecording,
                    cameraResetNonce = state.cameraResetNonce,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = { viewModel.triggerPetInteraction(PetInteraction.PET, keepPosition = true) },
                    onTapWorldStation = viewModel::handleWorldStationTap,
                    onTapEmptyGround = viewModel::handleEmptyGroundTap,
                    onNonLoopClipFinished = viewModel::onClipPlaybackCompleted,
                    onRecordFrameSample = viewModel::onRecordFrameSample,
                )
            }

            RendererPrototypeMode.FILAMENT_STUDIO -> {
                FilamentStudioViewport(
                    modifier = Modifier.fillMaxSize(),
                    pal = state.activePal,
                    playbackConfig = state.playbackConfig,
                    shaderMode = ShaderVisualMode.PBR_NATIVE,
                    lightingProfile = state.lightingProfile,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = { viewModel.triggerPetInteraction(PetInteraction.WAVE) },
                    onNonLoopClipFinished = viewModel::onClipPlaybackCompleted,
                )
            }

            RendererPrototypeMode.SCENEVIEW_COMPOSE -> {
                SceneViewViewport(
                    modifier = Modifier.fillMaxSize(),
                    pal = state.activePal,
                    environment = state.activeEnvironment,
                    playbackConfig = state.playbackConfig,
                    timeOfDayMode = state.timeOfDayMode,
                    lightingProfile = state.lightingProfile,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = { viewModel.triggerPetInteraction(PetInteraction.PET) },
                )
            }
        }

        // 2. Top-Right Clean-HUD Toggle (always visible so user can un-hide UI easily)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (state.hideHudForCleanView) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.isRecording) {
                        RecordingBadge(
                            elapsedSec = state.recordingElapsedSec,
                            onClick = viewModel::toggleVideoRecording,
                        )
                    } else {
                        HudCircleButton(
                            icon = Icons.Rounded.FiberManualRecord,
                            contentDescription = "Record portrait MP4",
                            tint = Color(0xFFFF5263),
                            onClick = viewModel::toggleVideoRecording,
                        )
                    }
                    HudCircleButton(
                        icon = Icons.Rounded.CameraAlt,
                        contentDescription = "Capture snapshot",
                        onClick = viewModel::captureCurrentViewport,
                    )
                    HudCircleButton(
                        icon = Icons.Rounded.Visibility,
                        contentDescription = "Show HUD",
                        onClick = viewModel::toggleCleanHud,
                    )
                }
            }
        }

        // 3. Portrait HUD Overlays (hidden when user toggles Clean View)
        AnimatedVisibility(
            visible = !state.hideHudForCleanView,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // --- TOP CONTROL CLUSTER ---
                TopControlPanel(
                    state = state,
                    onSelectPal = viewModel::selectPal,
                    onImportClick = { importLauncher.launch(arrayOf("*/*")) },
                    onSelectPrototype = viewModel::selectPrototypeMode,
                    onSelectEnvironment = viewModel::selectEnvironment,
                    onCycleTimeOfDay = {
                        val all = TimeOfDayMode.entries
                        val next = all[(all.indexOf(state.timeOfDayMode) + 1) % all.size]
                        viewModel.selectTimeOfDayMode(next)
                    },
                    onCaptureClick = { viewModel.openSheet(ActiveModalSheet.CAPTURE_AND_RECORDING) },
                    onQuickSnapshotClick = viewModel::captureCurrentViewport,
                    onToggleRecording = viewModel::toggleVideoRecording,
                    onToggleMute = viewModel::toggleMute,
                    onDiagnosticsClick = { viewModel.openSheet(ActiveModalSheet.DIAGNOSTICS_AND_ASSETS) },
                    onToggleCleanHud = viewModel::toggleCleanHud,
                )

                // --- FLOATING REACTION / TOAST / OFFLINE RENDER PILLS ---
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                ) {
                    if (state.prototypeMode == RendererPrototypeMode.PET_WORLD && state.cameraNavMode != CameraNavMode.ORBIT) {
                        VirtualMovePad(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 4.dp, bottom = 4.dp),
                            onMoveChanged = { mx, my ->
                                viewModel.navController.moveInputX = mx
                                viewModel.navController.moveInputY = my
                            },
                        )
                    }

                    val pillAlignment = if (
                        state.prototypeMode == RendererPrototypeMode.PET_WORLD &&
                        state.cameraNavMode != CameraNavMode.ORBIT
                    ) {
                        Alignment.TopCenter
                    } else {
                        Alignment.BottomCenter
                    }
                    Column(
                        modifier = Modifier.align(pillAlignment),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.isRenderingVideo) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                tonalElevation = 6.dp,
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Rendering 30 FPS HD Video... ${(state.videoRenderProgress * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    LinearProgressIndicator(
                                        progress = { state.videoRenderProgress.coerceIn(0f, 1f) },
                                        modifier = Modifier.width(180.dp),
                                    )
                                }
                            }
                        }

                        state.reactionBanner?.let { banner ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                tonalElevation = 6.dp,
                            ) {
                                Text(
                                    text = banner,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }

                        state.statusToast?.let { toast ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.clickable { viewModel.dismissToast() },
                            ) {
                                Text(
                                    text = toast,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                // --- BOTTOM DOCK (MODE-SPECIFIC) ---
                when (state.prototypeMode) {
                    RendererPrototypeMode.PET_WORLD -> PetWorldBottomDock(
                        state = state,
                        onInteraction = { viewModel.triggerPetInteraction(it) },
                        onSelectCameraNav = viewModel::selectCameraNavMode,
                        onToggleGrid = viewModel::toggleGrid,
                        onResetCamera = viewModel::resetCamera,
                        onBringPalHome = viewModel::bringPalToCenter,
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onOpenBindings = { viewModel.openSheet(ActiveModalSheet.CLIP_BINDINGS) },
                    )

                    RendererPrototypeMode.FILAMENT_STUDIO -> FilamentStudioBottomDock(
                        state = state,
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onPlaySequence = viewModel::playAnimationSequence,
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onToggleLoop = viewModel::toggleLoopEnabled,
                        onToggleAutoFlow = viewModel::toggleAutoFlow,
                        onToggleTurntable = viewModel::toggleAutoTurntable,
                        onToggleGrid = viewModel::toggleGrid,
                        onSetSpeed = viewModel::setPlaybackSpeed,
                        onScrub = viewModel::scrubNormalizedTime,
                        onSetCrossFade = viewModel::setCrossFadeDuration,
                        onSetScale = viewModel::setModelScaleMultiplier,
                        onSelectEyeExpression = viewModel::setEyeExpression,
                        onToggleAutoBlink = viewModel::toggleAutoBlink,
                        onSetMorphWeight = viewModel::setMorphWeight,
                        onResetMorphWeights = viewModel::resetMorphWeights,
                    )

                    RendererPrototypeMode.SCENEVIEW_COMPOSE -> SceneViewBottomDock(
                        state = state,
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onToggleLoop = viewModel::toggleLoopEnabled,
                        onSetSpeed = viewModel::setPlaybackSpeed,
                        onSetYaw = viewModel::setModelYaw,
                        onSetScale = viewModel::setModelScaleMultiplier,
                    )
                }
            }
        }

        // 4. Modal Sheets (Bindings / Inspector / Capture Gallery)
        GloopieModalSheets(
            state = state,
            onDismiss = { viewModel.openSheet(null) },
            onSaveClipOverride = viewModel::saveClipOverride,
            onImportGlbClick = {
                viewModel.openSheet(null)
                importLauncher.launch(arrayOf("*/*"))
            },
            onDeleteImportedPal = viewModel::deleteImportedPal,
            onCaptureNow = viewModel::captureCurrentViewport,
            onToggleRecord = viewModel::toggleVideoRecording,
            onDeleteSnapshot = viewModel::deleteSnapshot,
            onDeleteRecordedClip = viewModel::deleteRecordedClip,
        )
    }
}

@Composable
private fun TopControlPanel(
    state: GloopieUiState,
    onSelectPal: (String) -> Unit,
    onImportClick: () -> Unit,
    onSelectPrototype: (RendererPrototypeMode) -> Unit,
    onSelectEnvironment: (String) -> Unit,
    onCycleTimeOfDay: () -> Unit,
    onCaptureClick: () -> Unit,
    onQuickSnapshotClick: () -> Unit,
    onToggleRecording: () -> Unit,
    onToggleMute: () -> Unit,
    onDiagnosticsClick: () -> Unit,
    onToggleCleanHud: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Row 1: Pal selector + Action icon cluster
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.pals.forEach { pal ->
                    FilterChip(
                        selected = pal.id == state.selectedPalId,
                        onClick = { onSelectPal(pal.id) },
                        leadingIcon = if (pal.iconAssetPath != null) {
                            {
                                AssetBitmapIcon(
                                    assetPath = pal.iconAssetPath,
                                    contentDescription = pal.displayName,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape),
                                )
                            }
                        } else {
                            null
                        },
                        label = {
                            val shortPalName = when {
                                pal.displayName.equals("Gloopie Primo", ignoreCase = true) -> "Primo"
                                else -> pal.displayName
                            }
                            Text(
                                text = shortPalName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        ),
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = onImportClick,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(".GLB") },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    ),
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.isRecording) {
                    RecordingBadge(
                        elapsedSec = state.recordingElapsedSec,
                        onClick = onToggleRecording,
                    )
                } else {
                    HudCircleButton(
                        icon = Icons.Rounded.FiberManualRecord,
                        contentDescription = "Record portrait MP4",
                        tint = Color(0xFFFF5263),
                        onClick = onToggleRecording,
                    )
                }
                HudCircleButton(
                    icon = if (state.soundMuted) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = if (state.soundMuted) "Unmute sound" else "Mute sound",
                    onClick = onToggleMute,
                )
                HudCircleButton(
                    icon = Icons.Rounded.CameraAlt,
                    contentDescription = "Quick snapshot (hold gallery via Capture Hub)",
                    onClick = onQuickSnapshotClick,
                )
                HudCircleButton(
                    icon = Icons.Rounded.Info,
                    contentDescription = "Inspector & Capture Hub",
                    onClick = onDiagnosticsClick,
                )
                HudCircleButton(
                    icon = Icons.Rounded.VisibilityOff,
                    contentDescription = "Hide HUD",
                    onClick = onToggleCleanHud,
                )
            }
        }

        // Row 2: Prototype Switcher + Environment + Lighting + Gallery shortcut
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RendererPrototypeMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.prototypeMode == mode,
                    onClick = { onSelectPrototype(mode) },
                    label = { Text(mode.shortBadge) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                )
            }

            if (state.prototypeMode != RendererPrototypeMode.FILAMENT_STUDIO) {
                state.environments.forEach { env ->
                    val shortEnvName = when (env.id) {
                        "env_meadow" -> "Meadow"
                        "env_beach" -> "Cove"
                        "env_lagoon" -> "Lagoon"
                        else -> env.displayName
                    }
                    FilterChip(
                        selected = env.id == state.selectedEnvironmentId,
                        onClick = { onSelectEnvironment(env.id) },
                        label = { Text(shortEnvName) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        ),
                    )
                }
            }

            FilterChip(
                selected = false,
                onClick = onCycleTimeOfDay,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.WbSunny,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(state.lightingProfile.effectivePeriodLabel) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                ),
            )

            FilterChip(
                selected = false,
                onClick = onCaptureClick,
                label = { Text("Gallery (${state.snapshots.size + state.recordedClips.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                ),
            )
        }
    }
}

@Composable
private fun PetWorldBottomDock(
    state: GloopieUiState,
    onInteraction: (PetInteraction) -> Unit,
    onSelectCameraNav: (CameraNavMode) -> Unit,
    onToggleGrid: () -> Unit,
    onResetCamera: () -> Unit,
    onBringPalHome: () -> Unit,
    onSelectClip: (Int) -> Unit,
    onOpenBindings: () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header: Pal badges + Camera mode switcher + Grid + Reset + Clip bindings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.elementBadgePathsByPal[state.selectedPalId].orEmpty().forEach { badgePath ->
                        AssetBitmapIcon(
                            assetPath = badgePath,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    CameraNavMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.cameraNavMode == mode,
                            onClick = { onSelectCameraNav(mode) },
                            label = { Text(mode.shortBadge, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleGrid, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.GridOn,
                            contentDescription = "Toggle floor grid",
                            tint = if (state.playbackConfig.showGrid) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onResetCamera, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "Reset camera",
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onOpenBindings, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Configure clip state bindings",
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            // Interactive Prop & Emote Toybox Row (Tap Gloopie, Props, or Island Landmarks!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PetActionButton("Pet", Icons.Rounded.Favorite) { onInteraction(PetInteraction.PET) }
                PetActionButton(
                    label = "Berry",
                    icon = Icons.Rounded.Cookie,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.FEED],
                ) { onInteraction(PetInteraction.FEED) }
                PetActionButton(
                    label = "Cake",
                    icon = Icons.Rounded.Cake,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.CAKE],
                ) { onInteraction(PetInteraction.CAKE) }
                PetActionButton(
                    label = "Sphere",
                    icon = Icons.Rounded.SportsVolleyball,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.PLAY],
                ) { onInteraction(PetInteraction.PLAY) }
                PetActionButton(
                    label = if (state.currentActionState == com.example.pet_gloopie.model.PetActionState.SLEEP) "Wake" else "Cushion",
                    icon = Icons.Rounded.Bedtime,
                ) { onInteraction(PetInteraction.NAP) }
                PetActionButton(
                    label = "Bed",
                    icon = Icons.Rounded.Bedtime,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.BED],
                ) { onInteraction(PetInteraction.BED) }
                PetActionButton(
                    label = "Splash",
                    icon = Icons.Rounded.WaterDrop,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.SPLASH],
                ) { onInteraction(PetInteraction.SPLASH) }
                PetActionButton(
                    label = "InkJet",
                    icon = Icons.Rounded.FlashOn,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.INKJET],
                ) { onInteraction(PetInteraction.INKJET) }
                PetActionButton(
                    label = "Hop!",
                    icon = Icons.AutoMirrored.Rounded.DirectionsWalk,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.JUMP],
                ) { onInteraction(PetInteraction.JUMP) }
                PetActionButton("Wave", Icons.Rounded.WavingHand) { onInteraction(PetInteraction.WAVE) }
                PetActionButton("Bonk", Icons.Rounded.Refresh) { onInteraction(PetInteraction.BONK) }
                PetActionButton("Center", Icons.Rounded.MyLocation, onClick = onBringPalHome)
            }

            // Quick Native Clip Strip (dynamic from loaded .glb — tapping any clip cancels roaming)
            if (state.discoveredClips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${state.currentActionState.label} • Clips:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.discoveredClips.forEach { clip ->
                        FilterChip(
                            selected = clip.index == state.playbackConfig.selectedClipIndex,
                            onClick = { onSelectClip(clip.index) },
                            label = { Text(clip.name, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilamentStudioBottomDock(
    state: GloopieUiState,
    onSelectClip: (Int) -> Unit,
    onPlaySequence: (AnimationSequencePreset) -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleAutoFlow: () -> Unit,
    onToggleTurntable: () -> Unit,
    onToggleGrid: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onScrub: (Float?) -> Unit,
    onSetCrossFade: (Float) -> Unit,
    onSetScale: (Float) -> Unit,
    onSelectEyeExpression: (PalEyeExpression) -> Unit,
    onToggleAutoBlink: () -> Unit,
    onSetMorphWeight: (Int, Float) -> Unit,
    onResetMorphWeights: () -> Unit,
) {
    val cfg = state.playbackConfig
    val activeClip = state.activeClip

    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Dynamic Clip Selector (Raw 35-clip Inspector)
            if (state.discoveredClips.isEmpty()) {
                Text(
                    text = "No animation clips found in this .glb",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.discoveredClips.forEach { clip ->
                        FilterChip(
                            selected = clip.index == cfg.selectedClipIndex,
                            onClick = { onSelectClip(clip.index) },
                            label = {
                                Text(
                                    text = "${clip.name} (${String.format(Locale.US, "%.1fs", clip.durationSeconds)})",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }

            // Multi-Stage Animation Chain Presets (Start -> Loop -> End -> Idle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Chains:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold,
                )
                AnimationSequencePreset.entries.forEach { preset ->
                    FilterChip(
                        selected = false,
                        onClick = { onPlaySequence(preset) },
                        label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            // Playback Transport, Flow-to-Idle, Spin & Grid Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = cfg.isPlaying,
                    onClick = onTogglePlayPause,
                    leadingIcon = {
                        Icon(
                            imageVector = if (cfg.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(if (cfg.isPlaying) "Pause" else "Play") },
                )
                FilterChip(
                    selected = cfg.loopEnabled,
                    onClick = onToggleLoop,
                    leadingIcon = {
                        Icon(Icons.Rounded.Loop, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Loop") },
                )
                FilterChip(
                    selected = cfg.autoFlowToIdle,
                    onClick = onToggleAutoFlow,
                    label = { Text("Flow->Idle", style = MaterialTheme.typography.labelSmall) },
                )
                FilterChip(
                    selected = cfg.autoTurntable,
                    onClick = onToggleTurntable,
                    leadingIcon = {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Spin") },
                )
                FilterChip(
                    selected = cfg.showGrid,
                    onClick = onToggleGrid,
                    leadingIcon = {
                        Icon(Icons.Rounded.GridOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Grid") },
                )
            }

            // Timeline Scrub + Speed Chips
            if (activeClip != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (cfg.manualNormalizedTime != null) "Scrub" else "Speed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(46.dp),
                    )
                    Slider(
                        value = cfg.manualNormalizedTime ?: 0f,
                        onValueChange = { onScrub(it) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0.5f, 1.0f, 1.5f).forEach { spd ->
                            FilterChip(
                                selected = kotlin.math.abs(cfg.playbackSpeed - spd) < 0.05f && cfg.manualNormalizedTime == null,
                                onClick = {
                                    onScrub(null)
                                    onSetSpeed(spd)
                                },
                                label = { Text("${spd}x", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }

            // Crossfade & Scale Sliders
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Blend: ${String.format(Locale.US, "%.2fs", cfg.crossFadeDurationSec)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Slider(
                        value = cfg.crossFadeDurationSec,
                        onValueChange = onSetCrossFade,
                        valueRange = 0f..0.8f,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Scale: ${String.format(Locale.US, "%.2fx", cfg.modelScaleMultiplier)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Slider(
                        value = cfg.modelScaleMultiplier,
                        onValueChange = onSetScale,
                        valueRange = 0.5f..2.0f,
                    )
                }
            }

            // 2x4 Eye Expression Sprite Atlas Tester (PBR-Native Lit Alpha Cutout)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Eyes:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold,
                )
                FilterChip(
                    selected = cfg.autoBlinkEnabled,
                    onClick = onToggleAutoBlink,
                    label = { Text("Blink", style = MaterialTheme.typography.labelSmall) },
                )
                PalEyeExpression.entries.forEach { expr ->
                    FilterChip(
                        selected = cfg.eyeExpression == expr,
                        onClick = { onSelectEyeExpression(expr) },
                        label = { Text(expr.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            // Facial / Blendshape Morph Target Sliders (active automatically on models with shape keys)
            val morphNames = state.diagnostics.morphTargetNames
            if (morphNames.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Morph Targets (${morphNames.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    TextButton(
                        onClick = onResetMorphWeights,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("Reset", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 112.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    morphNames.forEachIndexed { idx, morphName ->
                        val weight = cfg.morphWeights.getOrElse(idx) { 0f }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = morphName,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(84.dp),
                            )
                            Slider(
                                value = weight,
                                onValueChange = { onSetMorphWeight(idx, it) },
                                valueRange = 0f..1f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SceneViewBottomDock(
    state: GloopieUiState,
    onSelectClip: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLoop: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetYaw: (Float) -> Unit,
    onSetScale: (Float) -> Unit,
) {
    val cfg = state.playbackConfig

    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "SceneView 4.79.0 Compose DSL Prototype",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.secondary,
            )

            if (state.discoveredClips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.discoveredClips.forEach { clip ->
                        FilterChip(
                            selected = clip.index == cfg.selectedClipIndex,
                            onClick = { onSelectClip(clip.index) },
                            label = { Text(clip.name, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = cfg.isPlaying,
                    onClick = onTogglePlayPause,
                    label = { Text(if (cfg.isPlaying) "Pause" else "Play", maxLines = 1, softWrap = false) },
                )
                FilterChip(
                    selected = cfg.loopEnabled,
                    onClick = onToggleLoop,
                    label = { Text("Loop", maxLines = 1, softWrap = false) },
                )
                listOf(0.5f, 1.0f, 1.5f).forEach { spd ->
                    FilterChip(
                        selected = kotlin.math.abs(cfg.playbackSpeed - spd) < 0.05f,
                        onClick = { onSetSpeed(spd) },
                        label = { Text("${spd}x", maxLines = 1, softWrap = false) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Yaw: ${cfg.modelYawDegrees.toInt()}°",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Slider(
                        value = cfg.modelYawDegrees,
                        onValueChange = onSetYaw,
                        valueRange = -180f..180f,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Scale: ${String.format(Locale.US, "%.2fx", cfg.modelScaleMultiplier)}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Slider(
                        value = cfg.modelScaleMultiplier,
                        onValueChange = onSetScale,
                        valueRange = 0.5f..2.0f,
                    )
                }
            }
        }
    }
}

@Composable
private fun VirtualMovePad(
    modifier: Modifier = Modifier,
    onMoveChanged: (Float, Float) -> Unit,
) {
    var knobX by remember { mutableFloatStateOf(0f) }
    var knobY by remember { mutableFloatStateOf(0f) }
    val maxRadiusPx = 68f

    Box(
        modifier = modifier
            .size(106.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.28f))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        knobX = 0f
                        knobY = 0f
                        onMoveChanged(0f, 0f)
                    },
                    onDragCancel = {
                        knobX = 0f
                        knobY = 0f
                        onMoveChanged(0f, 0f)
                    },
                ) { change, dragAmount ->
                    change.consume()
                    val nx = knobX + dragAmount.x
                    val ny = knobY + dragAmount.y
                    val dist = hypot(nx, ny).coerceAtLeast(1e-4f)
                    val scale = if (dist > maxRadiusPx) maxRadiusPx / dist else 1f
                    knobX = nx * scale
                    knobY = ny * scale
                    onMoveChanged(knobX / maxRadiusPx, -knobY / maxRadiusPx)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(knobX.roundToInt(), knobY.roundToInt()) }
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.55f)),
        )
    }
}

@Composable
private fun PetActionButton(
    label: String,
    icon: ImageVector,
    iconAssetPath: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (iconAssetPath != null) {
                AssetBitmapIcon(
                    assetPath = iconAssetPath,
                    contentDescription = label,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun AssetBitmapIcon(
    assetPath: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap = remember(assetPath) {
        runCatching {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    }
}

@Composable
private fun HudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
        modifier = Modifier.size(34.dp),
        onClick = onClick,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun RecordingBadge(
    elapsedSec: Int,
    onClick: () -> Unit,
) {
    val mins = elapsedSec / 60
    val secs = elapsedSec % 60
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFFD92B3A),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = "Stop recording",
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = String.format(Locale.US, "%d:%02d", mins, secs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
