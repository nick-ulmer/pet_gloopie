package com.example.pet_gloopie.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsVolleyball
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.TimeOfDayMode
import com.example.pet_gloopie.render.FilamentStudioViewport
import com.example.pet_gloopie.render.PetWorldFilamentViewport
import com.example.pet_gloopie.render.SceneViewViewport
import java.util.Locale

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
                    shaderMode = state.shaderMode,
                    lightingProfile = state.lightingProfile,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = { viewModel.triggerPetInteraction(PetInteraction.PET) },
                )
            }

            RendererPrototypeMode.FILAMENT_STUDIO -> {
                FilamentStudioViewport(
                    modifier = Modifier.fillMaxSize(),
                    pal = state.activePal,
                    playbackConfig = state.playbackConfig,
                    shaderMode = state.shaderMode,
                    lightingProfile = state.lightingProfile,
                    onSurfaceReady = viewModel::registerActiveSurface,
                    onModelLoaded = viewModel::onModelLoaded,
                    onModelLoadError = viewModel::onModelLoadError,
                    onTapPal = { viewModel.triggerPetInteraction(PetInteraction.WAVE) },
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
                ) {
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
                    onDiagnosticsClick = { viewModel.openSheet(ActiveModalSheet.DIAGNOSTICS_AND_ASSETS) },
                    onToggleCleanHud = viewModel::toggleCleanHud,
                )

                // --- FLOATING REACTION / TOAST PILLS ---
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.reactionBanner?.let { banner ->
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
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
                            modifier = Modifier.clickable { viewModel.dismissToast() },
                        ) {
                            Text(
                                text = toast,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                // --- BOTTOM DOCK (MODE-SPECIFIC) ---
                when (state.prototypeMode) {
                    RendererPrototypeMode.PET_WORLD -> PetWorldBottomDock(
                        state = state,
                        onInteraction = viewModel::triggerPetInteraction,
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onOpenBindings = { viewModel.openSheet(ActiveModalSheet.CLIP_BINDINGS) },
                    )

                    RendererPrototypeMode.FILAMENT_STUDIO -> FilamentStudioBottomDock(
                        state = state,
                        onSelectClip = { idx -> viewModel.selectAnimationClip(idx) },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onToggleLoop = viewModel::toggleLoopEnabled,
                        onToggleTurntable = viewModel::toggleAutoTurntable,
                        onSetSpeed = viewModel::setPlaybackSpeed,
                        onScrub = viewModel::scrubNormalizedTime,
                        onSetCrossFade = viewModel::setCrossFadeDuration,
                        onSetScale = viewModel::setModelScaleMultiplier,
                        onSelectShader = viewModel::selectShaderMode,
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
            onDeleteSnapshot = viewModel::deleteSnapshot,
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
                        label = {
                            Text(
                                text = pal.displayName,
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

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    FilterChip(
                        selected = env.id == state.selectedEnvironmentId,
                        onClick = { onSelectEnvironment(env.id) },
                        label = { Text(env.displayName) },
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
                label = { Text("Gallery (${state.snapshots.size})") },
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
    onSelectClip: (Int) -> Unit,
    onOpenBindings: () -> Unit,
) {
    val stats = state.petStats
    val xpCap = PetGameEngine.xpForNextLevel(stats.level)
    val moodLine = PetGameEngine.describeMood(stats)

    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header: Pal level + mood diagnosis + Bindings button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Lv.${stats.level}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "${stats.xp}/$xpCap XP • ${state.currentActionState.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = moodLine,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                }

                IconButton(onClick = onOpenBindings) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Configure clip state bindings",
                    )
                }
            }

            // 4 Core Stat Bars
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatMeter("Hunger", stats.hunger, Color(0xFF4BE0B8), Modifier.weight(1f))
                StatMeter("Mood", stats.mood, Color(0xFFFFD54F), Modifier.weight(1f))
                StatMeter("Energy", stats.energy, Color(0xFF38B6FF), Modifier.weight(1f))
                StatMeter("Bond", stats.affection, Color(0xFFFF6E9F), Modifier.weight(1f))
            }

            // Interactive Care Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PetActionButton("Pet", Icons.Rounded.Favorite) { onInteraction(PetInteraction.PET) }
                PetActionButton("Feed", Icons.Rounded.Cookie) { onInteraction(PetInteraction.FEED) }
                PetActionButton("Play", Icons.Rounded.SportsVolleyball) { onInteraction(PetInteraction.PLAY) }
                PetActionButton(
                    if (stats.isSleeping) "Wake" else "Nap",
                    Icons.Rounded.Bedtime,
                ) { onInteraction(PetInteraction.NAP) }
                PetActionButton("Wave", Icons.Rounded.WavingHand) { onInteraction(PetInteraction.WAVE) }
                PetActionButton("Splash", Icons.Rounded.WaterDrop) { onInteraction(PetInteraction.SPLASH) }
            }

            // Quick Native Clip Strip (dynamic from loaded .glb!)
            if (state.discoveredClips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Clips:",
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
    onTogglePlayPause: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleTurntable: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onScrub: (Float?) -> Unit,
    onSetCrossFade: (Float) -> Unit,
    onSetScale: (Float) -> Unit,
    onSelectShader: (ShaderVisualMode) -> Unit,
) {
    val cfg = state.playbackConfig
    val activeClip = state.activeClip

    ElevatedCard(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Dynamic Clip Selector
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

            // Playback Transport & Speed Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        selected = cfg.autoTurntable,
                        onClick = onToggleTurntable,
                        leadingIcon = {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Spin") },
                    )
                }

                Text(
                    text = "${String.format(Locale.US, "%.2fx", cfg.playbackSpeed)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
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

            // Runtime MaterialBuilder Shader Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ShaderVisualMode.entries.forEach { shader ->
                    FilterChip(
                        selected = state.shaderMode == shader,
                        onClick = { onSelectShader(shader) },
                        label = { Text(shader.label, style = MaterialTheme.typography.labelSmall) },
                    )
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
private fun StatMeter(
    label: String,
    value: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${value.toInt()}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
    }
}

@Composable
private fun PetActionButton(
    label: String,
    icon: ImageVector,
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
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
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
private fun HudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
        modifier = Modifier.size(38.dp),
        onClick = onClick,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
