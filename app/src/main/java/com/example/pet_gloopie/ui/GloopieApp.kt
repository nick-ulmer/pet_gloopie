package com.example.pet_gloopie.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsVolleyball
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pet_gloopie.model.AnimationClipInfo
import com.example.pet_gloopie.model.AnimationSequencePreset
import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.CaptureResolutionPreset
import com.example.pet_gloopie.model.CustomAnimationEntry
import com.example.pet_gloopie.model.CustomPoseEntry
import com.example.pet_gloopie.model.FramingAspectPreset
import com.example.pet_gloopie.model.NormalizedCropRect
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PoseBoneGroup
import com.example.pet_gloopie.model.PoseSourceCategory
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TentacleCurlPreset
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
    val importPoseLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomPoseGlb(uri)
        }
    }
    val importAnimLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomAnimationGlb(uri)
        }
    }

    val skyTop = Color(state.lightingProfile.skyTopColorHex)
    val skyBottom = Color(state.lightingProfile.skyBottomColorHex)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { sz -> viewModel.updateViewportDimensions(sz.width, sz.height) }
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
                    moodStat = state.petStats.mood,
                    energyStat = state.petStats.energy,
                    headLookEnabled = state.headLookEnabled,
                    studioRimLight = state.captureSettings.studioRimLight,
                    activeCustomAnimation = state.activeCustomParsedAnim,
                    isTimelineRecording = state.isRecording,
                    cameraResetNonce = state.cameraResetNonce,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onFrameSampleProviderReady = viewModel::registerFrameSampleProvider,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = viewModel::handleTapPal,
                    onTapWorldStation = viewModel::handleWorldStationTap,
                    onTapWorldItem = viewModel::pickUpWorldItem,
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
                    studioRimLight = state.captureSettings.studioRimLight,
                    activeCustomAnimation = state.activeCustomParsedAnim,
                    isTimelineRecording = state.isRecording,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onFrameSampleProviderReady = viewModel::registerFrameSampleProvider,
                    onPoseGizmoScreenPos = viewModel::updateActivePoseGizmoPos,
                    onSelectBoneByTap = viewModel::selectSingleBoneByTap,
                    onDragBoneDelta = viewModel::nudgeBoneDragDelta,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = { viewModel.triggerPetInteraction(PetInteraction.WAVE) },
                    onNonLoopClipFinished = viewModel::onClipPlaybackCompleted,
                    onRecordFrameSample = viewModel::onRecordFrameSample,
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

        // 1b. Pose Gizmo Handle (interactive 3D joint reticle in Studio Pose Mode)
        val gizmoNorm = state.activePoseGizmoNormPos
        var studioTabIdx by remember { mutableIntStateOf(0) }
        if (state.prototypeMode == RendererPrototypeMode.FILAMENT_STUDIO &&
            state.playbackConfig.poseModeEnabled &&
            studioTabIdx == 1 &&
            gizmoNorm != null &&
            !state.hideHudForCleanView
        ) {
            PoseGizmoOverlay(
                normX = gizmoNorm.first,
                normY = gizmoNorm.second,
                boneLabel = if (state.playbackConfig.selectedBoneGroup == PoseBoneGroup.SINGLE_BONE) {
                    state.playbackConfig.selectedSingleBoneName
                } else {
                    state.playbackConfig.selectedBoneGroup.label
                },
            )
        }

        // 1c. True Sub-Frustum Capture Framing Rectangle Overlay (for Photo & 30 FPS / WebP Video)
        if (state.captureSettings.showFramingRect && !state.hideHudForCleanView) {
            val cropRect = viewModel.computeNormalizedCropRect(
                settings = state.captureSettings,
                widthPx = state.viewportWidthPx,
                heightPx = state.viewportHeightPx,
            )
            FramingRectOverlay(
                cropRect = cropRect,
                aspectLabel = state.captureSettings.aspectPreset.label,
                resolutionLabel = state.captureSettings.resolutionPreset.label,
                transparentBg = state.captureSettings.transparentBackground,
                adjustEnabled = state.captureSettings.adjustFramingRect,
                onToggleAdjust = viewModel::toggleAdjustFramingRect,
                onDragFrame = viewModel::moveFramingRectBy,
            )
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
                    onSelectTimeOfDay = viewModel::selectTimeOfDayMode,
                    onCaptureClick = { viewModel.openSheet(ActiveModalSheet.CAPTURE_AND_RECORDING) },
                    onQuickSnapshotClick = viewModel::captureCurrentViewport,
                    onToggleRecording = viewModel::toggleVideoRecording,
                    onToggleFramingRect = viewModel::toggleFramingRect,
                    onToggleMute = viewModel::toggleMute,
                    onDiagnosticsClick = { viewModel.openSheet(ActiveModalSheet.DIAGNOSTICS_AND_ASSETS) },
                    onToggleCleanHud = viewModel::toggleCleanHud,
                )

                // --- FLOATING VIEWPORT / SIMULTANEOUS MULTI-TOUCH 1P & 3P OVERLAY ---
                val isNavOverlayActive = state.prototypeMode == RendererPrototypeMode.PET_WORLD &&
                    state.cameraNavMode != CameraNavMode.ORBIT

                var knobX by remember { mutableFloatStateOf(0f) }
                var knobY by remember { mutableFloatStateOf(0f) }
                var padBoundsInBox by remember { mutableStateOf<Rect?>(null) }
                var boxRootOffset by remember { mutableStateOf(Offset.Zero) }

                DisposableEffect(isNavOverlayActive) {
                    onDispose {
                        knobX = 0f
                        knobY = 0f
                        viewModel.navController.moveInputX = 0f
                        viewModel.navController.moveInputY = 0f
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .onGloballyPositioned { coords ->
                            boxRootOffset = coords.positionInRoot()
                        }
                        .then(
                            if (isNavOverlayActive) {
                                Modifier.pointerInput(state.cameraNavMode) {
                                    val maxRadiusPx = 74f
                                    var movePointerId: PointerId? = null
                                    var lookPointerId: PointerId? = null
                                    var lookLastPos = Offset.Zero
                                    var lookDownTimeMs = 0L
                                    var lookMovedDist = 0f

                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            for (change in event.changes) {
                                                if (change.changedToDown()) {
                                                    if (change.isConsumed) continue
                                                    val bounds = padBoundsInBox
                                                    if (bounds != null && bounds.contains(change.position) && movePointerId == null) {
                                                        movePointerId = change.id
                                                        val center = bounds.center
                                                        val dx = change.position.x - center.x
                                                        val dy = change.position.y - center.y
                                                        val dist = hypot(dx, dy).coerceAtLeast(1e-4f)
                                                        val scale = if (dist > maxRadiusPx) maxRadiusPx / dist else 1f
                                                        knobX = dx * scale
                                                        knobY = dy * scale
                                                        viewModel.navController.moveInputX = knobX / maxRadiusPx
                                                        viewModel.navController.moveInputY = -knobY / maxRadiusPx
                                                        change.consume()
                                                    } else if (lookPointerId == null) {
                                                        lookPointerId = change.id
                                                        lookLastPos = change.position
                                                        lookDownTimeMs = System.currentTimeMillis()
                                                        lookMovedDist = 0f
                                                        change.consume()
                                                    }
                                                } else if (change.id == movePointerId) {
                                                    if (!change.pressed || change.changedToUpIgnoreConsumed()) {
                                                        movePointerId = null
                                                        knobX = 0f
                                                        knobY = 0f
                                                        viewModel.navController.moveInputX = 0f
                                                        viewModel.navController.moveInputY = 0f
                                                        change.consume()
                                                    } else {
                                                        val center = padBoundsInBox?.center ?: change.position
                                                        val dx = change.position.x - center.x
                                                        val dy = change.position.y - center.y
                                                        val dist = hypot(dx, dy).coerceAtLeast(1e-4f)
                                                        val scale = if (dist > maxRadiusPx) maxRadiusPx / dist else 1f
                                                        knobX = dx * scale
                                                        knobY = dy * scale
                                                        viewModel.navController.moveInputX = knobX / maxRadiusPx
                                                        viewModel.navController.moveInputY = -knobY / maxRadiusPx
                                                        change.consume()
                                                    }
                                                } else if (change.id == lookPointerId) {
                                                    if (!change.pressed || change.changedToUpIgnoreConsumed()) {
                                                        val dt = System.currentTimeMillis() - lookDownTimeMs
                                                        if (lookMovedDist < 22f && dt < 280L) {
                                                            viewModel.navController.onSurfaceTap?.invoke(
                                                                change.position.x + boxRootOffset.x,
                                                                change.position.y + boxRootOffset.y,
                                                            )
                                                        }
                                                        lookPointerId = null
                                                        change.consume()
                                                    } else {
                                                        val dx = change.position.x - lookLastPos.x
                                                        val dy = change.position.y - lookLastPos.y
                                                        lookMovedDist += hypot(dx, dy)
                                                        lookLastPos = change.position
                                                        viewModel.navController.applyLookDrag(dx, dy)
                                                        change.consume()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }
                        ),
                ) {
                    if (isNavOverlayActive) {
                        VirtualMovePadDisplay(
                            knobX = knobX,
                            knobY = knobY,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 4.dp, bottom = 4.dp)
                                .onGloballyPositioned { coords ->
                                    padBoundsInBox = coords.boundsInParent()
                                },
                        )
                    }

                    if (isNavOverlayActive) {
                        state.nearbyHint?.let { hintText ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                tonalElevation = 6.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 4.dp, bottom = 6.dp)
                                    .clickable { viewModel.performContextualWorldAction() },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PanTool,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = hintText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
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
                        if (!isNavOverlayActive) {
                            state.nearbyHint?.let { hintText ->
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    tonalElevation = 6.dp,
                                    modifier = Modifier.clickable { viewModel.performContextualWorldAction() },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PanTool,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = hintText,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                        if (state.isRenderingVideo || state.isRenderingSnapshot) {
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
                                        text = if (state.isRenderingSnapshot) {
                                            "Rendering ${state.captureSettings.resolutionPreset.label} ${if (state.captureSettings.transparentBackground) "Transparent PNG" else "Photo"}..."
                                        } else {
                                            val kindLabel = if (state.captureSettings.transparentBackground) "Transparent WebP" else "${state.captureSettings.resolutionPreset.label} 30 FPS MP4"
                                            "Rendering $kindLabel... ${(state.videoRenderProgress * 100).toInt()}%"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (state.isRenderingVideo) {
                                        LinearProgressIndicator(
                                            progress = { state.videoRenderProgress.coerceIn(0f, 1f) },
                                            modifier = Modifier.width(180.dp),
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.width(180.dp))
                                    }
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
                        onContextualWorldAction = viewModel::performContextualWorldAction,
                        onSelectCameraNav = viewModel::selectCameraNavMode,
                        onToggleGrid = viewModel::toggleGrid,
                        onToggleAutonomousAi = viewModel::toggleAutonomousAi,
                        onToggleFollowVisitor = viewModel::toggleFollowVisitor,
                        onSetWalkSpeed = viewModel::setWalkSpeedScale,
                        onSetLookSensitivity = viewModel::setLookSensitivityScale,
                        onResetCamera = viewModel::resetCamera,
                        onBringPalHome = viewModel::bringPalToCenter,
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onOpenBindings = { viewModel.openSheet(ActiveModalSheet.CLIP_BINDINGS) },
                    )

                    RendererPrototypeMode.FILAMENT_STUDIO -> FilamentStudioBottomDock(
                        state = state,
                        selectedTab = studioTabIdx,
                        onSelectTab = { studioTabIdx = it },
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onSelectCustomAnim = viewModel::selectCustomAnimation,
                        onImportCustomAnim = { importAnimLauncher.launch(arrayOf("*/*")) },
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
                        onTogglePoseMode = viewModel::togglePoseMode,
                        onTogglePoseDrag = viewModel::togglePoseDragToRotate,
                        onSelectBoneGroup = viewModel::selectPoseBoneGroup,
                        currentBoneEuler = viewModel.getCurrentBoneGroupEuler(),
                        onSetBoneEuler = viewModel::setBoneGroupRotation,
                        onApplyTentaclePreset = viewModel::applyTentacleCurlPreset,
                        onMirrorPose = viewModel::mirrorLeftRightPose,
                        onResetPose = viewModel::resetCurrentPose,
                        onSavePose = viewModel::saveCurrentPose,
                        onApplySavedPose = viewModel::applySavedPose,
                        onDeletePose = viewModel::deleteCustomPose,
                        onImportPoseGlb = { importPoseLauncher.launch(arrayOf("*/*")) },
                        onToggleTransparentBg = viewModel::toggleTransparentBackground,
                        onToggleStudioRim = viewModel::toggleStudioRimLight,
                        onToggleDepthOfField = viewModel::toggleDepthOfField,
                        onSelectAspectPreset = viewModel::setFramingAspectPreset,
                        onSelectResolution = viewModel::setCaptureResolution,
                        onSetFrameScale = viewModel::setFramingRectScale,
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
            onImportCustomPoseClick = {
                viewModel.openSheet(null)
                importPoseLauncher.launch(arrayOf("*/*"))
            },
            onImportCustomAnimClick = {
                viewModel.openSheet(null)
                importAnimLauncher.launch(arrayOf("*/*"))
            },
            onDeleteImportedPal = viewModel::deleteImportedPal,
            onCaptureNow = viewModel::captureCurrentViewport,
            onToggleRecord = viewModel::toggleVideoRecording,
            onSelectAspectPreset = viewModel::setFramingAspectPreset,
            onSelectResolutionPreset = viewModel::setCaptureResolution,
            onToggleFramingRect = viewModel::toggleFramingRect,
            onToggleTransparentBg = viewModel::toggleTransparentBackground,
            onToggleStudioRim = viewModel::toggleStudioRimLight,
            onToggleDepthOfField = viewModel::toggleDepthOfField,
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
    onSelectTimeOfDay: (TimeOfDayMode) -> Unit,
    onCaptureClick: () -> Unit,
    onQuickSnapshotClick: () -> Unit,
    onToggleRecording: () -> Unit,
    onToggleFramingRect: () -> Unit,
    onToggleMute: () -> Unit,
    onDiagnosticsClick: () -> Unit,
    onToggleCleanHud: () -> Unit,
) {
    var palMenuOpen by remember { mutableStateOf(false) }
    var modeMenuOpen by remember { mutableStateOf(false) }
    var envMenuOpen by remember { mutableStateOf(false) }
    var timeMenuOpen by remember { mutableStateOf(false) }

    val activePal = state.activePal
    val activePalShort = when {
        activePal?.displayName.equals("Gloopie Primo", ignoreCase = true) -> "Primo"
        else -> activePal?.displayName ?: "Gloopie"
    }
    val activeEnvShort = when (state.activeEnvironment?.id) {
        "env_meadow" -> "Meadow"
        "env_beach" -> "Cove"
        "env_lagoon" -> "Lagoon"
        else -> state.activeEnvironment?.displayName ?: "World"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Row 1: Pal dropdown + Utility icon cluster
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box {
                HudDropdownChip(
                    label = activePalShort,
                    leadingIconAsset = activePal?.iconAssetPath,
                    onClick = { palMenuOpen = true },
                )
                DropdownMenu(
                    expanded = palMenuOpen,
                    onDismissRequest = { palMenuOpen = false },
                ) {
                    state.pals.forEach { pal ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = pal.displayName,
                                    fontWeight = if (pal.id == state.selectedPalId) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            leadingIcon = if (pal.iconAssetPath != null) {
                                {
                                    AssetBitmapIcon(
                                        assetPath = pal.iconAssetPath,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                palMenuOpen = false
                                onSelectPal(pal.id)
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Import Custom .GLB") },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        onClick = {
                            palMenuOpen = false
                            onImportClick()
                        },
                    )
                }
            }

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
                    icon = Icons.Rounded.CropFree,
                    contentDescription = "Toggle capture framing box",
                    tint = if (state.captureSettings.showFramingRect) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    onClick = onToggleFramingRect,
                )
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
                    contentDescription = "Quick snapshot",
                    onClick = onQuickSnapshotClick,
                )
                HudCircleButton(
                    icon = Icons.Rounded.Info,
                    contentDescription = "Inspector & Assets",
                    onClick = onDiagnosticsClick,
                )
                HudCircleButton(
                    icon = Icons.Rounded.VisibilityOff,
                    contentDescription = "Hide HUD",
                    onClick = onToggleCleanHud,
                )
            }
        }

        // Row 2: Clean Dropdown Selectors (Mode / Place / Time / Gallery)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                HudDropdownChip(
                    label = state.prototypeMode.shortBadge,
                    onClick = { modeMenuOpen = true },
                )
                DropdownMenu(
                    expanded = modeMenuOpen,
                    onDismissRequest = { modeMenuOpen = false },
                ) {
                    RendererPrototypeMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = mode.title,
                                        fontWeight = if (state.prototypeMode == mode) FontWeight.Bold else FontWeight.Medium,
                                    )
                                    Text(
                                        text = mode.shortBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            onClick = {
                                modeMenuOpen = false
                                onSelectPrototype(mode)
                            },
                        )
                    }
                }
            }

            if (state.prototypeMode != RendererPrototypeMode.FILAMENT_STUDIO) {
                Box {
                    HudDropdownChip(
                        label = activeEnvShort,
                        onClick = { envMenuOpen = true },
                    )
                    DropdownMenu(
                        expanded = envMenuOpen,
                        onDismissRequest = { envMenuOpen = false },
                    ) {
                        state.environments.forEach { env ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = env.displayName,
                                        fontWeight = if (env.id == state.selectedEnvironmentId) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    envMenuOpen = false
                                    onSelectEnvironment(env.id)
                                },
                            )
                        }
                    }
                }
            }

            val shortTimeLabel = when (state.timeOfDayMode) {
                TimeOfDayMode.AUTO_SYSTEM -> state.lightingProfile.effectivePeriodLabel.substringBefore(" ")
                else -> state.timeOfDayMode.label
            }
            Box {
                HudDropdownChip(
                    label = shortTimeLabel,
                    leadingIconVector = Icons.Rounded.WbSunny,
                    onClick = { timeMenuOpen = true },
                )
                DropdownMenu(
                    expanded = timeMenuOpen,
                    onDismissRequest = { timeMenuOpen = false },
                ) {
                    TimeOfDayMode.entries.forEach { tod ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = tod.label,
                                    fontWeight = if (tod == state.timeOfDayMode) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                timeMenuOpen = false
                                onSelectTimeOfDay(tod)
                            },
                        )
                    }
                }
            }

            FilterChip(
                selected = false,
                onClick = onCaptureClick,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Capture settings",
                        modifier = Modifier.size(15.dp),
                    )
                },
                label = {
                    val tag = if (state.captureSettings.transparentBackground) {
                        "${state.captureSettings.resolutionPreset.label} α"
                    } else {
                        state.captureSettings.resolutionPreset.label
                    }
                    Text(
                        text = tag,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                ),
            )
        }
    }
}

@Composable
private fun HudDropdownChip(
    label: String,
    leadingIconAsset: String? = null,
    leadingIconVector: ImageVector? = null,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (leadingIconAsset != null) {
                AssetBitmapIcon(
                    assetPath = leadingIconAsset,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape),
                )
            } else if (leadingIconVector != null) {
                Icon(
                    imageVector = leadingIconVector,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun PetWorldBottomDock(
    state: GloopieUiState,
    onInteraction: (PetInteraction) -> Unit,
    onContextualWorldAction: () -> Unit,
    onSelectCameraNav: (CameraNavMode) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleAutonomousAi: () -> Unit,
    onToggleFollowVisitor: () -> Unit,
    onSetWalkSpeed: (Float) -> Unit,
    onSetLookSensitivity: (Float) -> Unit,
    onResetCamera: () -> Unit,
    onBringPalHome: () -> Unit,
    onSelectClip: (Int) -> Unit,
    onOpenBindings: () -> Unit,
) {
    var showSensitivitySliders by remember { mutableStateOf(false) }
    var clipsMenuOpen by remember { mutableStateOf(false) }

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
            // Header: Pal badges + Camera mode switcher + Sens + Tucked Clips + Grid + Reset + Bindings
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
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    state.elementBadgePathsByPal[state.selectedPalId].orEmpty().forEach { badgePath ->
                        AssetBitmapIcon(
                            assetPath = badgePath,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    CameraNavMode.entries.forEach { mode ->
                        val sel = state.cameraNavMode == mode
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.clickable { onSelectCameraNav(mode) },
                        ) {
                            Text(
                                text = mode.shortBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (state.autonomousAiEnabled) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.clickable(onClick = onToggleAutonomousAi),
                    ) {
                        Text(
                            text = if (state.autonomousAiEnabled) "AI" else "AI Off",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.autonomousAiEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                    if (state.cameraNavMode != CameraNavMode.ORBIT) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (state.followVisitorEnabled) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.clickable(onClick = onToggleFollowVisitor),
                        ) {
                            Text(
                                text = "Follow",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.followVisitorEnabled) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.cameraNavMode != CameraNavMode.ORBIT) {
                        IconButton(
                            onClick = { showSensitivitySliders = !showSensitivitySliders },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = "Movement & look sensitivity",
                                tint = if (showSensitivitySliders) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                    if (state.discoveredClips.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { clipsMenuOpen = true }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Animation,
                                    contentDescription = "Manual Animation Clips",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = clipsMenuOpen,
                                onDismissRequest = { clipsMenuOpen = false },
                                modifier = Modifier.heightIn(max = 320.dp),
                            ) {
                                state.discoveredClips.forEach { clip ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = formatClipDisplayName(clip.name),
                                                fontWeight = if (clip.index == state.playbackConfig.selectedClipIndex) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                            )
                                        },
                                        onClick = {
                                            clipsMenuOpen = false
                                            onSelectClip(clip.index)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = onToggleGrid, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.GridOn,
                            contentDescription = "Toggle floor grid",
                            tint = if (state.playbackConfig.showGrid) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(onClick = onResetCamera, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "Reset camera",
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(onClick = onOpenBindings, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Configure clip state bindings",
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            if (showSensitivitySliders && state.cameraNavMode != CameraNavMode.ORBIT) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Look: ${String.format(Locale.US, "%.2fx", state.lookSensitivityScale)}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Slider(
                            value = state.lookSensitivityScale,
                            onValueChange = onSetLookSensitivity,
                            valueRange = 0.25f..2.0f,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Walk: ${String.format(Locale.US, "%.2fx", state.walkSpeedScale)}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Slider(
                            value = state.walkSpeedScale,
                            onValueChange = onSetWalkSpeed,
                            valueRange = 0.30f..3.0f,
                        )
                    }
                }
            }

            // Interactive Prop & World Action Row (focused cleanly on interactions, not raw clips)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.heldWorldItem?.let { held ->
                    PetActionButton("Give ${held.displayName}", Icons.Rounded.Favorite) {
                        onContextualWorldAction()
                    }
                }
                PetActionButton("Pet", Icons.Rounded.Favorite) { onInteraction(PetInteraction.PET) }
                PetActionButton(
                    label = "Berry",
                    icon = Icons.Rounded.Cookie,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.FEED],
                ) { onInteraction(PetInteraction.FEED) }
                PetActionButton(
                    label = "Bread",
                    icon = Icons.Rounded.Cake,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.CAKE],
                ) { onInteraction(PetInteraction.CAKE) }
                PetActionButton(
                    label = "Sphere",
                    icon = Icons.Rounded.SportsVolleyball,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.PLAY],
                ) { onInteraction(PetInteraction.PLAY) }
                val isSleeping = state.currentActionState == PetActionState.SLEEP
                PetActionButton(
                    label = if (isSleeping) "Wake" else "Cushion",
                    icon = Icons.Rounded.Bedtime,
                ) { onInteraction(PetInteraction.NAP) }
                PetActionButton(
                    label = if (isSleeping) "Wake Bed" else "Bed",
                    icon = Icons.Rounded.Bedtime,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.BED],
                ) { onInteraction(PetInteraction.BED) }
                PetActionButton(
                    label = "Pool",
                    icon = Icons.Rounded.WaterDrop,
                    iconAssetPath = state.careIconsByInteraction[PetInteraction.SPLASH],
                ) { onInteraction(PetInteraction.SPLASH) }
                PetActionButton(
                    label = if (state.isCarryingPal) "Put Down" else "Pick Up",
                    icon = Icons.Rounded.PanTool,
                ) { onInteraction(PetInteraction.PICK_UP) }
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
                PetActionButton("Center", Icons.Rounded.MyLocation, onClick = onBringPalHome)
            }
        }
    }
}

@Composable
private fun FilamentStudioBottomDock(
    state: GloopieUiState,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onSelectClip: (Int) -> Unit,
    onSelectCustomAnim: (CustomAnimationEntry?) -> Unit,
    onImportCustomAnim: () -> Unit,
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
    onTogglePoseMode: () -> Unit,
    onTogglePoseDrag: () -> Unit,
    onSelectBoneGroup: (PoseBoneGroup) -> Unit,
    currentBoneEuler: FloatArray,
    onSetBoneEuler: (Float, Float, Float) -> Unit,
    onApplyTentaclePreset: (TentacleCurlPreset) -> Unit,
    onMirrorPose: () -> Unit,
    onResetPose: () -> Unit,
    onSavePose: (String) -> Unit,
    onApplySavedPose: (CustomPoseEntry) -> Unit,
    onDeletePose: (CustomPoseEntry) -> Unit,
    onImportPoseGlb: () -> Unit,
    onToggleTransparentBg: () -> Unit,
    onToggleStudioRim: () -> Unit,
    onToggleDepthOfField: () -> Unit,
    onSelectAspectPreset: (FramingAspectPreset) -> Unit,
    onSelectResolution: (CaptureResolutionPreset) -> Unit,
    onSetFrameScale: (Float) -> Unit,
) {
    val cfg = state.playbackConfig
    val activeClip = state.activeClip
    val cs = state.captureSettings
    var showCustomClipsCategory by remember { mutableStateOf(false) }
    var showSavePoseDialog by remember { mutableStateOf(false) }
    var savePoseNameDraft by remember { mutableStateOf("") }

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
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Compact Studio Tab Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { onSelectTab(0) },
                    leadingIcon = { Icon(Icons.Rounded.Animation, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Clips", style = MaterialTheme.typography.labelSmall) },
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = {
                        onSelectTab(1)
                        if (!cfg.poseModeEnabled) onTogglePoseMode()
                    },
                    leadingIcon = { Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Pose & Curl", style = MaterialTheme.typography.labelSmall) },
                )
                FilterChip(
                    selected = selectedTab == 2,
                    onClick = { onSelectTab(2) },
                    leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Photo & Look", style = MaterialTheme.typography.labelSmall) },
                )
            }

            when (selectedTab) {
                0 -> {
                    // Tab 0: Native Palworld Clips vs Custom Blender Animations
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = !showCustomClipsCategory && cfg.activeCustomAnimationId == null,
                            onClick = {
                                showCustomClipsCategory = false
                                onSelectCustomAnim(null)
                            },
                            label = {
                                Text(
                                    "Native (${state.discoveredClips.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                        FilterChip(
                            selected = showCustomClipsCategory || cfg.activeCustomAnimationId != null,
                            onClick = { showCustomClipsCategory = true },
                            label = {
                                Text(
                                    "Custom (${state.customAnimations.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = onImportCustomAnim,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text("Blender", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                        }
                    }

                    if (showCustomClipsCategory) {
                        if (state.customAnimations.isEmpty()) {
                            Text(
                                text = "No custom animations yet. Drop .glb in `assets/custom/animations/` or tap + Blender Anim.",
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
                                state.customAnimations.forEach { entry ->
                                    FilterChip(
                                        selected = cfg.activeCustomAnimationId == entry.id,
                                        onClick = { onSelectCustomAnim(entry) },
                                        label = {
                                            Text(
                                                "${entry.name} (${String.format(Locale.US, "%.1fs", entry.durationSeconds)})",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    } else if (state.discoveredClips.isEmpty()) {
                        Text(
                            text = "No native animation clips found in this .glb",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        ClipDropdownSelector(
                            clips = state.discoveredClips,
                            selectedIndex = cfg.selectedClipIndex,
                            onSelectClip = onSelectClip,
                        )
                    }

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
                            leadingIcon = { Icon(Icons.Rounded.Loop, contentDescription = null, modifier = Modifier.size(16.dp)) },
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
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Spin") },
                        )
                        FilterChip(
                            selected = cfg.showGrid,
                            onClick = onToggleGrid,
                            leadingIcon = { Icon(Icons.Rounded.GridOn, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Grid") },
                        )
                    }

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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Blend: ${String.format(Locale.US, "%.2fs", cfg.crossFadeDurationSec)}",
                                style = MaterialTheme.typography.labelSmall,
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
                            )
                            Slider(
                                value = cfg.modelScaleMultiplier,
                                onValueChange = onSetScale,
                                valueRange = 0.5f..2.0f,
                            )
                        }
                    }
                }

                1 -> {
                    // Tab 1: In-App Pose Mode + Drag Gizmo + Tentacle Curl Presets + Saved/Blender Poses
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = cfg.poseModeEnabled,
                            onClick = onTogglePoseMode,
                            label = { Text(if (cfg.poseModeEnabled) "Pose ON" else "Enable Pose", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = cfg.poseDragToRotate,
                            onClick = onTogglePoseDrag,
                            label = { Text("Drag Ring", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = false,
                            onClick = onMirrorPose,
                            leadingIcon = { Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = { Text("Mirror", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = false,
                            onClick = onResetPose,
                            label = { Text("Reset", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = showSavePoseDialog,
                            onClick = { showSavePoseDialog = !showSavePoseDialog },
                            leadingIcon = { Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = { Text("Save", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = false,
                            onClick = onImportPoseGlb,
                            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = { Text("Blender .GLB", style = MaterialTheme.typography.labelSmall) },
                        )
                    }

                    if (showSavePoseDialog) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = savePoseNameDraft,
                                onValueChange = { savePoseNameDraft = it },
                                placeholder = { Text("Pose name...", style = MaterialTheme.typography.labelSmall) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    onSavePose(savePoseNameDraft)
                                    savePoseNameDraft = ""
                                    showSavePoseDialog = false
                                },
                            ) {
                                Text("Save")
                            }
                        }
                    }

                    // Tentacle Curl Presets
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Curls:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TentacleCurlPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = false,
                                onClick = { onApplyTentaclePreset(preset) },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    // Bone Group Selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PoseBoneGroup.entries.forEach { grp ->
                            val lbl = if (grp == PoseBoneGroup.SINGLE_BONE) {
                                cfg.selectedSingleBoneName
                            } else {
                                grp.label
                            }
                            FilterChip(
                                selected = cfg.selectedBoneGroup == grp,
                                onClick = { onSelectBoneGroup(grp) },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    // Pitch / Yaw / Roll Sliders
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Pitch ${currentBoneEuler[0].toInt()}°", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(68.dp))
                            Slider(
                                value = currentBoneEuler[0],
                                onValueChange = { onSetBoneEuler(it, currentBoneEuler[1], currentBoneEuler[2]) },
                                valueRange = -110f..110f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Yaw ${currentBoneEuler[1].toInt()}°", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(68.dp))
                            Slider(
                                value = currentBoneEuler[1],
                                onValueChange = { onSetBoneEuler(currentBoneEuler[0], it, currentBoneEuler[2]) },
                                valueRange = -110f..110f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Roll ${currentBoneEuler[2].toInt()}°", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(68.dp))
                            Slider(
                                value = currentBoneEuler[2],
                                onValueChange = { onSetBoneEuler(currentBoneEuler[0], currentBoneEuler[1], it) },
                                valueRange = -110f..110f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (state.customPoses.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Saved:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            state.customPoses.forEach { pose ->
                                FilterChip(
                                    selected = cfg.activePoseId == pose.id,
                                    onClick = { onApplySavedPose(pose) },
                                    label = {
                                        val prefix = if (pose.category == PoseSourceCategory.CUSTOM_BLENDER) "[B] " else ""
                                        Text("$prefix${pose.name}", style = MaterialTheme.typography.labelSmall)
                                    },
                                    trailingIcon = if (pose.category == PoseSourceCategory.CUSTOM_IN_APP) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Delete pose",
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clickable { onDeletePose(pose) },
                                            )
                                        }
                                    } else null,
                                )
                            }
                        }
                    }
                }

                2 -> {
                    // Tab 2: Photo & Video Resolution, Framing Box, Transparency, Rim Light, Eyes & Morphs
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

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = cs.transparentBackground,
                            onClick = onToggleTransparentBg,
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = {
                                Text(
                                    if (cs.transparentBackground) "Alpha PNG/WebP" else "Transparent BG",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                        FilterChip(
                            selected = cs.studioRimLight,
                            onClick = onToggleStudioRim,
                            label = { Text("3-Pt Rim", style = MaterialTheme.typography.labelSmall) },
                        )
                        FilterChip(
                            selected = cs.depthOfFieldEnabled,
                            onClick = onToggleDepthOfField,
                            label = { Text("DoF", style = MaterialTheme.typography.labelSmall) },
                        )
                        CaptureResolutionPreset.entries.forEach { res ->
                            FilterChip(
                                selected = cs.resolutionPreset == res,
                                onClick = { onSelectResolution(res) },
                                label = { Text(res.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Frame:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        FramingAspectPreset.entries.forEach { aspect ->
                            FilterChip(
                                selected = cs.aspectPreset == aspect,
                                onClick = { onSelectAspectPreset(aspect) },
                                label = { Text(aspect.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    if (cs.showFramingRect) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Box Size", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(60.dp))
                            Slider(
                                value = cs.frameScale,
                                onValueChange = onSetFrameScale,
                                valueRange = 0.44f..0.95f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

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
                                .heightIn(max = 96.dp)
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
    }
}

@Composable
private fun PoseGizmoOverlay(
    normX: Float,
    normY: Float,
    boneLabel: String,
) {
    var boxW by remember { mutableFloatStateOf(1f) }
    var boxH by remember { mutableFloatStateOf(1f) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                boxW = it.width.coerceAtLeast(1).toFloat()
                boxH = it.height.coerceAtLeast(1).toFloat()
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = normX * size.width
            val cy = normY * size.height
            drawCircle(
                color = Color(0x5538E4FF),
                radius = 34f,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = Color(0xFF38E4FF),
                radius = 34f,
                center = Offset(cx, cy),
                style = Stroke(width = 3.5f),
            )
            drawCircle(
                color = Color.White,
                radius = 6f,
                center = Offset(cx, cy),
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xCC0D1B2A),
            modifier = Modifier.offset {
                IntOffset(
                    x = ((normX * boxW) - 42f).toInt().coerceIn(8, (boxW - 96f).toInt().coerceAtLeast(8)),
                    y = ((normY * boxH) - 86f).toInt().coerceIn(8, (boxH - 42f).toInt().coerceAtLeast(8)),
                )
            },
        ) {
            Text(
                text = boneLabel,
                color = Color(0xFF7CEEFF),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun FramingRectOverlay(
    cropRect: NormalizedCropRect,
    aspectLabel: String,
    resolutionLabel: String,
    transparentBg: Boolean,
    adjustEnabled: Boolean,
    onToggleAdjust: () -> Unit,
    onDragFrame: (Float, Float) -> Unit,
) {
    var totalW by remember { mutableFloatStateOf(1080f) }
    var totalH by remember { mutableFloatStateOf(1920f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                totalW = it.width.coerceAtLeast(1).toFloat()
                totalH = it.height.coerceAtLeast(1).toFloat()
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val l = cropRect.left * size.width
            val t = cropRect.top * size.height
            val r = cropRect.right * size.width
            val b = cropRect.bottom * size.height
            val rw = (r - l).coerceAtLeast(1f)
            val rh = (b - t).coerceAtLeast(1f)
            val dimColor = Color.Black.copy(alpha = 0.42f)

            // 4 semi-transparent outer vignette regions
            drawRect(dimColor, Offset.Zero, Size(size.width, t))
            drawRect(dimColor, Offset(0f, b), Size(size.width, (size.height - b).coerceAtLeast(0f)))
            drawRect(dimColor, Offset(0f, t), Size(l, rh))
            drawRect(dimColor, Offset(r, t), Size((size.width - r).coerceAtLeast(0f), rh))

            // Frame rectangle border + rule-of-thirds guides
            drawRect(
                color = if (transparentBg) Color(0xFF6EF7D2) else Color.White,
                topLeft = Offset(l, t),
                size = Size(rw, rh),
                style = Stroke(width = 3f),
            )
            val thirdColor = Color.White.copy(alpha = 0.28f)
            drawLine(thirdColor, Offset(l + rw / 3f, t), Offset(l + rw / 3f, b), strokeWidth = 1.5f)
            drawLine(thirdColor, Offset(l + (2f * rw) / 3f, t), Offset(l + (2f * rw) / 3f, b), strokeWidth = 1.5f)
            drawLine(thirdColor, Offset(l, t + rh / 3f), Offset(r, t + rh / 3f), strokeWidth = 1.5f)
            drawLine(thirdColor, Offset(l, t + (2f * rh) / 3f), Offset(r, t + (2f * rh) / 3f), strokeWidth = 1.5f)
        }

        // Draggable interior area ONLY when adjustEnabled is true (locked passes touches cleanly to 3D orbit/tap)
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        if (adjustEnabled) {
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (cropRect.left * totalW).toInt(),
                            (cropRect.top * totalH).toInt(),
                        )
                    }
                    .size(
                        width = ((cropRect.widthFrac * totalW) / density).dp,
                        height = ((cropRect.heightFrac * totalH) / density).dp,
                    )
                    .pointerInput(totalW, totalH) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDragFrame(dragAmount.x / totalW, dragAmount.y / totalH)
                        }
                    },
            )
        }

        // Top badge & Lock/Move toggle pill: above box for wide/square boxes, cleanly below Top HUD for tall boxes
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xD90E1B2A),
            modifier = Modifier
                .offset {
                    val boxTopPx = cropRect.top * totalH
                    val desiredY = if (boxTopPx > 440f) {
                        (boxTopPx - 74f).toInt()
                    } else {
                        (boxTopPx + 10f).toInt().coerceAtLeast(358)
                    }
                    IntOffset(
                        x = (cropRect.left * totalW + 10f).toInt().coerceIn(12, (totalW - 260f).toInt().coerceAtLeast(12)),
                        y = desiredY.coerceIn(358, (totalH - 120f).toInt().coerceAtLeast(358)),
                    )
                }
                .clickable(onClick = onToggleAdjust),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (adjustEnabled) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color(0xFF6EF7D2),
                    modifier = Modifier.size(13.dp),
                )
                val fmtLabel = if (transparentBg) "Alpha PNG/WebP" else "30 FPS MP4"
                Text(
                    text = "$aspectLabel • $resolutionLabel • $fmtLabel • ${if (adjustEnabled) "Drag Frame" else "Cam Active"}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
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
                ClipDropdownSelector(
                    clips = state.discoveredClips,
                    selectedIndex = cfg.selectedClipIndex,
                    onSelectClip = onSelectClip,
                )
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

private fun formatClipDisplayName(raw: String): String {
    return raw
        .removePrefix("AS_OctopusGirl_Neutral_")
        .removePrefix("AS_OctopusGirl_")
        .removePrefix("AS_")
        .ifBlank { raw }
}

@Composable
private fun ClipDropdownSelector(
    clips: List<AnimationClipInfo>,
    selectedIndex: Int,
    onSelectClip: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val active = clips.getOrNull(selectedIndex) ?: clips.firstOrNull() ?: return
    val currentPos = clips.indexOfFirst { it.index == active.index }.coerceAtLeast(0)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(
            onClick = {
                val prev = if (currentPos > 0) clips[currentPos - 1].index else clips.last().index
                onSelectClip(prev)
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous clip")
        }

        Box(modifier = Modifier.weight(1f)) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${formatClipDisplayName(active.name)} (${String.format(Locale.US, "%.1fs", active.durationSeconds)})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Choose animation clip",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 320.dp),
            ) {
                clips.forEach { clip ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "${formatClipDisplayName(clip.name)} (${String.format(Locale.US, "%.1fs", clip.durationSeconds)})",
                                fontWeight = if (clip.index == active.index) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelectClip(clip.index)
                        },
                    )
                }
            }
        }

        IconButton(
            onClick = {
                val next = if (currentPos + 1 < clips.size) clips[currentPos + 1].index else clips.first().index
                onSelectClip(next)
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next clip")
        }
    }
}

@Composable
private fun VirtualMovePadDisplay(
    knobX: Float,
    knobY: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(106.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.28f)),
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
