package com.example.pet_gloopie.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pet_gloopie.animation.AnimationClipMapper
import com.example.pet_gloopie.capture.RecordingPipelineOption
import com.example.pet_gloopie.model.CaptureResolutionPreset
import com.example.pet_gloopie.model.CapturedSnapshot
import com.example.pet_gloopie.model.FramingAspectPreset
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.RecordedClip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Modal bottom sheets for:
 * 1. Dynamic animation-to-pet-state binding overrides ([ActiveModalSheet.CLIP_BINDINGS])
 * 2. Mesh/skeleton/morph diagnostics, drop-in guide, and runtime `.glb` management ([ActiveModalSheet.DIAGNOSTICS_AND_ASSETS])
 * 3. `PixelCopy` snapshot gallery & future portrait video recording roadmap ([ActiveModalSheet.CAPTURE_AND_RECORDING])
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GloopieModalSheets(
    state: GloopieUiState,
    onDismiss: () -> Unit,
    onSaveClipOverride: (PetActionState, String?) -> Unit,
    onImportGlbClick: () -> Unit,
    onImportCustomPoseClick: () -> Unit,
    onImportCustomAnimClick: () -> Unit,
    onDeleteImportedPal: (PalAssetOption) -> Unit,
    onCaptureNow: () -> Unit,
    onToggleRecord: () -> Unit,
    onDeleteSnapshot: (CapturedSnapshot) -> Unit,
    onDeleteRecordedClip: (RecordedClip) -> Unit,
    onSelectAspectPreset: (FramingAspectPreset) -> Unit,
    onSelectResolutionPreset: (CaptureResolutionPreset) -> Unit,
    onToggleFramingRect: () -> Unit,
    onToggleTransparentBg: () -> Unit,
    onToggleStudioRim: () -> Unit,
    onToggleDepthOfField: () -> Unit,
) {
    val activeSheet = state.activeModalSheet ?: return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        when (activeSheet) {
            ActiveModalSheet.CLIP_BINDINGS -> ClipBindingsSheetContent(
                state = state,
                onSaveClipOverride = onSaveClipOverride,
            )

            ActiveModalSheet.DIAGNOSTICS_AND_ASSETS -> DiagnosticsAndAssetsSheetContent(
                state = state,
                onImportGlbClick = onImportGlbClick,
                onImportCustomPoseClick = onImportCustomPoseClick,
                onImportCustomAnimClick = onImportCustomAnimClick,
                onDeleteImportedPal = onDeleteImportedPal,
            )

            ActiveModalSheet.CAPTURE_AND_RECORDING -> CaptureAndRecordingSheetContent(
                state = state,
                onCaptureNow = onCaptureNow,
                onToggleRecord = onToggleRecord,
                onDeleteSnapshot = onDeleteSnapshot,
                onDeleteRecordedClip = onDeleteRecordedClip,
                onSelectAspectPreset = onSelectAspectPreset,
                onSelectResolutionPreset = onSelectResolutionPreset,
                onToggleFramingRect = onToggleFramingRect,
                onToggleTransparentBg = onToggleTransparentBg,
                onToggleStudioRim = onToggleStudioRim,
                onToggleDepthOfField = onToggleDepthOfField,
            )
        }
    }
}

@Composable
private fun ClipBindingsSheetContent(
    state: GloopieUiState,
    onSaveClipOverride: (PetActionState, String?) -> Unit,
) {
    val palId = state.selectedPalId
    val currentOverrides = state.clipOverridesByPal[palId].orEmpty()
    val clips = state.discoveredClips

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Animation State Bindings (${state.activePal?.displayName ?: "Pal"})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Pet World automatically matches discovered .glb clips by keywords. Override any action below once your real Palworld clips are loaded.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (clips.isEmpty()) {
            Text(
                text = "No skeletal animation clips discovered in the current model.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary,
            )
        } else {
            for (action in PetActionState.entries) {
                val resolvedIdx = AnimationClipMapper.resolveClipIndexForState(
                    clips = clips,
                    targetState = action,
                    manualOverrides = currentOverrides,
                )
                val resolvedName = resolvedIdx?.let { clips.getOrNull(it)?.name } ?: "None"
                val explicitName = currentOverrides[action]

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (explicitName != null) "Manual: $explicitName" else "Auto -> $resolvedName",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = explicitName == null,
                            onClick = { onSaveClipOverride(action, null) },
                            label = { Text("Auto") },
                        )
                        clips.forEach { clip ->
                            FilterChip(
                                selected = explicitName == clip.name,
                                onClick = { onSaveClipOverride(action, clip.name) },
                                label = { Text(clip.name) },
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun DiagnosticsAndAssetsSheetContent(
    state: GloopieUiState,
    onImportGlbClick: () -> Unit,
    onImportCustomPoseClick: () -> Unit,
    onImportCustomAnimClick: () -> Unit,
    onDeleteImportedPal: (PalAssetOption) -> Unit,
) {
    val diag = state.diagnostics
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Model Inspector & Asset Pipeline",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DiagRow("Active Source", diag.sourceLabel)
                DiagRow("Asset Status", if (diag.isPlaceholder) "Bundled Rigged Placeholder" else "Real / Imported .GLB")
                DiagRow("Entities / Renderables", "${diag.entityCount} / ${diag.renderableCount}")
                DiagRow("Animations / Joints", "${diag.animationCount} clips / ${diag.jointCount} joints")
                DiagRow("Morph Targets", "${diag.morphTargetCount}")
                if (diag.morphTargetNames.isNotEmpty()) {
                    DiagRow("Shape Keys", diag.morphTargetNames.joinToString(", "))
                }
                DiagRow("Raw Bounding Span", String.format(Locale.US, "%.2f units (auto-scaled to 1.15m)", diag.boundingExtentMeters))
                DiagRow("Load Time", "${diag.loadDurationMs} ms")
                if (diag.errorMessage != null) {
                    Text(
                        text = "Error: ${diag.errorMessage}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Button(
            onClick = onImportGlbClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Import Full Pal Model (.GLB)")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onImportCustomPoseClick,
                modifier = Modifier.weight(1f),
            ) {
                Text("+ Blender Pose .GLB", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            OutlinedButton(
                onClick = onImportCustomAnimClick,
                modifier = Modifier.weight(1f),
            ) {
                Text("+ Blender Anim .GLB", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }

        val imported = state.pals.filter { it.isUserImported }
        if (imported.isNotEmpty()) {
            Text(
                text = "Imported Models",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            imported.forEach { pal ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pal.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(pal.tagline, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onDeleteImportedPal(pal) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete imported model")
                    }
                }
            }
        }

        HorizontalDivider()
        Text(
            text = "Palworld Game-Native Asset Paths (Private / Gitignored)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• app/src/main/assets/pals/gloopie/{gloopie.glb,icon.png}\n" +
                "• app/src/main/assets/pals/gloopie_primo/{gloopie_primo.glb,icon.png}\n" +
                "• app/src/main/assets/environments/custom/{meadow,beach,lagoon}.glb\n" +
                "• app/src/main/assets/props/*.glb & icons_and_ui/ & audio/custom/\n" +
                "Tip: Run `python tools/import_bundle.py <bundle_dir>` for native exports.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()
        Text(
            text = "Custom Blender Poses & Animations (${state.customPoses.size} poses, ${state.customAnimations.size} anims)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• Repo folders (separate from Palworld native): app/src/main/assets/custom/poses/ and app/src/main/assets/custom/animations/\n" +
                "• On-device imports & saved poses store cleanly in internal `custom_poses/` and `custom_animations/`.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.interactionLog.isNotEmpty()) {
            HorizontalDivider()
            Text(
                text = "Recent Pet Activity",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            state.interactionLog.take(6).forEach { entry ->
                Text(
                    text = "• $entry",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun CaptureAndRecordingSheetContent(
    state: GloopieUiState,
    onCaptureNow: () -> Unit,
    onToggleRecord: () -> Unit,
    onDeleteSnapshot: (CapturedSnapshot) -> Unit,
    onDeleteRecordedClip: (RecordedClip) -> Unit,
    onSelectAspectPreset: (FramingAspectPreset) -> Unit,
    onSelectResolutionPreset: (CaptureResolutionPreset) -> Unit,
    onToggleFramingRect: () -> Unit,
    onToggleTransparentBg: () -> Unit,
    onToggleStudioRim: () -> Unit,
    onToggleDepthOfField: () -> Unit,
) {
    val snapshots = state.snapshots
    val recordedClips = state.recordedClips
    val isRecording = state.isRecording
    val recordingElapsedSec = state.recordingElapsedSec
    val cs = state.captureSettings
    val formatter = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "High-Res Capture & Transparent Export Hub",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )

        // Resolution, Framing Aspect & Transparent/Quality Settings
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Output Quality (4x MSAA + SSAO + Soft Shadows)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CaptureResolutionPreset.entries.forEach { res ->
                        FilterChip(
                            selected = cs.resolutionPreset == res,
                            onClick = { onSelectResolutionPreset(res) },
                            label = { Text("${res.label} (${res.subtitle})", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                Text(
                    text = "Framing Box Aspect (True Projection, Not Post-Crop)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FramingAspectPreset.entries.forEach { aspect ->
                        FilterChip(
                            selected = cs.aspectPreset == aspect,
                            onClick = { onSelectAspectPreset(aspect) },
                            label = { Text(aspect.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                    FilterChip(
                        selected = cs.showFramingRect,
                        onClick = onToggleFramingRect,
                        leadingIcon = { Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(15.dp)) },
                        label = { Text(if (cs.showFramingRect) "Box On" else "Show Box", style = MaterialTheme.typography.labelSmall) },
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = cs.transparentBackground,
                        onClick = onToggleTransparentBg,
                        label = {
                            Text(
                                text = if (cs.transparentBackground) "Transparent BG (PNG / WebP)" else "Transparent BG",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                    FilterChip(
                        selected = cs.studioRimLight,
                        onClick = onToggleStudioRim,
                        label = { Text("3-Pt Rim Light", style = MaterialTheme.typography.labelSmall) },
                    )
                    FilterChip(
                        selected = cs.depthOfFieldEnabled,
                        onClick = onToggleDepthOfField,
                        label = { Text("Portrait DoF", style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onCaptureNow,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Snapshot", maxLines = 1)
            }

            Button(
                onClick = onToggleRecord,
                colors = if (isRecording) {
                    ButtonDefaults.buttonColors(containerColor = Color(0xFFD92B3A))
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Videocam,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isRecording) "Stop (${recordingElapsedSec}s)" else "Record", maxLines = 1)
            }
        }

        HorizontalDivider()
        Text(
            text = "Saved Portrait Videos (${recordedClips.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )

        if (recordedClips.isEmpty()) {
            Text(
                text = "No portrait MP4 clips recorded yet. Tap Record above or the red dot in the top bar!",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            recordedClips.forEach { clip ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = clip.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (clip.isTransparentWebp) {
                                "Transparent WebP • ${clip.durationSec}s • Pictures/GloopiePet • ${formatter.format(Date(clip.timestampEpochMs))}"
                            } else {
                                "30 FPS MP4 • ${clip.durationSec}s • Movies/GloopiePet • ${formatter.format(Date(clip.timestampEpochMs))}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDeleteRecordedClip(clip) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete video clip")
                    }
                }
            }
        }

        HorizontalDivider()
        Text(
            text = "Saved Snapshots (${snapshots.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )

        if (snapshots.isEmpty()) {
            Text(
                text = "No snapshots captured yet. Tap Snapshot above or the camera icon in the top bar!",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            snapshots.forEach { snap ->
                val bmp = remember(snap.filePath) {
                    BitmapFactory.decodeFile(snap.filePath)?.asImageBitmap()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = snap.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = snap.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatter.format(Date(snap.timestampEpochMs)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDeleteSnapshot(snap) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete snapshot")
                    }
                }
            }
        }

        HorizontalDivider()
        Text(
            text = "Capture & Recording Architecture",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        RecordingPipelineOption.entries.forEach { opt ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = if (opt == RecordingPipelineOption.PIXEL_COPY_SNAPSHOT) {
                            Icons.Rounded.AutoAwesome
                        } else {
                            Icons.Rounded.Videocam
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(opt.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(opt.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
