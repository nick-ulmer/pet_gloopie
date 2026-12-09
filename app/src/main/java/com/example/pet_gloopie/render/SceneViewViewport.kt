package com.example.pet_gloopie.render

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.TimeOfDayMode
import com.google.android.filament.IndirectLight
import com.google.android.filament.Skybox
import com.google.android.filament.gltfio.FilamentInstance
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.SceneView
import io.github.sceneview.environment.Environment
import io.github.sceneview.node.DynamicSkyNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberOnGestureListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * **Prototype 3: Declarative SceneView 4.x Compose Viewport**.
 *
 * Uses `io.github.sceneview:sceneview:4.79.0` (which runs atop Filament `1.77.3`) to contrast
 * declarative Compose node syntax (`SceneView { ModelNode(...) DynamicSkyNode(...) }`) against our
 * lower-level Filament engines ([PetWorldFilamentViewport] and [FilamentStudioViewport]).
 *
 * Key SceneView details:
 * - `DynamicSkyNode` provides a directional sun `LightNode` only (it does not create a Skybox),
 *   so we also supply a matching `rememberEnvironment(engine, key = lightingProfile)` with a
 *   colored `Skybox` and 3-band Spherical Harmonics `IndirectLight` to prevent a black background.
 * - SceneView's `rememberEngine()` and `rememberModelLoader(engine)` automatically release native
 *   assets when leaving composition; when swapping models in place, we yield one frame via
 *   `withFrameNanos` before destroying the replaced asset so `ModelNode` detaches first.
 */
@Composable
fun SceneViewViewport(
    modifier: Modifier = Modifier,
    pal: PalAssetOption?,
    environment: EnvironmentOption?,
    playbackConfig: PlaybackConfig,
    timeOfDayMode: TimeOfDayMode,
    lightingProfile: SceneLightingProfile,
    onSurfaceReady: (SurfaceView?) -> Unit,
    onModelLoaded: (ModelDiagnostics, List<String>, List<Float>) -> Unit,
    onModelLoadError: (String, String) -> Unit,
    onTapPal: () -> Unit,
) {
    val context = LocalContext.current
    val hostRootView = LocalView.current
    val assetCatalog = remember(context) { AssetCatalog(context) }

    val latestOnTapPal by rememberUpdatedState(onTapPal)
    val latestOnModelLoaded by rememberUpdatedState(onModelLoaded)
    val latestOnModelError by rememberUpdatedState(onModelLoadError)

    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val materialLoader = rememberMaterialLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)

    // Portrait framing: pulled back & aimed slightly lower so Gloopie + island sit clearly above
    // the bottom SceneView control dock.
    val cameraManipulator = rememberCameraManipulator(
        orbitHomePosition = Float3(0.45f, 1.80f, 5.15f),
        targetPosition = Float3(0f, -0.18f, 0f),
    )

    val sceneEnvironment = rememberEnvironment(
        engine = engine,
        isOpaque = true,
        key = lightingProfile.effectivePeriodLabel,
    ) {
        buildSceneViewEnvironment(engine, lightingProfile)
    }

    var palInstance by remember { mutableStateOf<FilamentInstance?>(null) }
    var envInstance by remember { mutableStateOf<FilamentInstance?>(null) }

    // Locate the underlying SurfaceView created by SceneView so PixelCopy snapshots also work
    // in this prototype.
    LaunchedEffect(hostRootView) {
        var found: SurfaceView? = null
        repeat(8) {
            if (!isActive) return@LaunchedEffect
            found = findFirstSurfaceView(hostRootView)
            if (found != null) return@repeat
            delay(100L)
        }
        onSurfaceReady(found)
    }
    DisposableEffect(Unit) {
        onDispose { onSurfaceReady(null) }
    }

    // Load Pal .glb via SceneView's ModelLoader (supports both APK assets and imported files)
    LaunchedEffect(pal?.id, pal?.localFilePath, pal?.assetPath) {
        val targetPal = pal ?: return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        val oldInstance = palInstance

        runCatchingCancellable {
            val buf = withContext(Dispatchers.IO) { assetCatalog.readPalGlbBytes(targetPal) }
            val inst = modelLoader.createModelInstance(buf)
            palInstance = inst

            val anim = inst.animator
            val names = (0 until anim.animationCount).map { idx ->
                anim.getAnimationName(idx).ifBlank { "Clip_${idx + 1}" }
            }
            val durations = (0 until anim.animationCount).map { idx ->
                anim.getAnimationDuration(idx)
            }
            val diag = FilamentLightingHelper.extractDiagnostics(
                pal = targetPal,
                asset = inst.asset,
                engine = engine,
                loadDurationMs = System.currentTimeMillis() - t0,
            )
            latestOnModelLoaded(diag, names, durations)

            if (oldInstance != null && oldInstance !== inst) {
                withFrameNanos { }
                runCatching { modelLoader.destroyModel(oldInstance.asset) }
            }
        }.onFailure { err ->
            latestOnModelError(targetPal.displayName, err.message ?: "SceneView failed to load .glb")
        }
    }

    // Load optional environment diorama .glb
    LaunchedEffect(environment?.id, environment?.glbAssetPath) {
        val oldEnv = envInstance
        val path = environment?.glbAssetPath
        if (path == null) {
            envInstance = null
            if (oldEnv != null) {
                withFrameNanos { }
                runCatching { modelLoader.destroyModel(oldEnv.asset) }
            }
            return@LaunchedEffect
        }

        runCatchingCancellable {
            val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes(path) }
            val newEnv = modelLoader.createModelInstance(buf)
            envInstance = newEnv
            if (oldEnv != null && oldEnv !== newEnv) {
                withFrameNanos { }
                runCatching { modelLoader.destroyModel(oldEnv.asset) }
            }
        }
    }

    // Map TimeOfDayMode to SceneView DynamicSkyNode normalized hour-of-day [0..24]
    val skyHour = when (timeOfDayMode) {
        TimeOfDayMode.MORNING -> 8.5f
        TimeOfDayMode.AFTERNOON -> 13.0f
        TimeOfDayMode.GOLDEN_HOUR -> 18.2f
        TimeOfDayMode.STARLIGHT_NIGHT -> 23.0f
        TimeOfDayMode.AUTO_SYSTEM -> if (lightingProfile.isNight) 22.5f else 13.0f
    }

    val activeClipName = remember(palInstance, playbackConfig.selectedClipIndex) {
        val anim = palInstance?.animator
        if (anim != null && anim.animationCount > 0) {
            val idx = playbackConfig.selectedClipIndex.coerceIn(0, anim.animationCount - 1)
            anim.getAnimationName(idx).takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    Box(modifier = modifier) {
        SceneView(
            modifier = Modifier.fillMaxSize(),
            engine = engine,
            modelLoader = modelLoader,
            materialLoader = materialLoader,
            environmentLoader = environmentLoader,
            environment = sceneEnvironment,
            cameraNode = rememberCameraNode(engine) {
                position = Float3(0.45f, 1.80f, 5.15f)
            },
            cameraManipulator = cameraManipulator,
            onGestureListener = rememberOnGestureListener(
                onSingleTapConfirmed = { _, node ->
                    if (node != null) {
                        latestOnTapPal()
                    }
                }
            ),
        ) {
            DynamicSkyNode(
                timeOfDay = skyHour,
                turbidity = 2.6f,
                sunIntensity = if (lightingProfile.isNight) 0.45f else 1.25f,
            )

            envInstance?.let { env ->
                ModelNode(
                    modelInstance = env,
                    autoAnimate = false,
                    position = Float3(0f, 0f, 0f),
                )
            }

            palInstance?.let { inst ->
                ModelNode(
                    modelInstance = inst,
                    autoAnimate = playbackConfig.isPlaying,
                    animationName = activeClipName,
                    animationLoop = playbackConfig.loopEnabled,
                    animationSpeed = playbackConfig.playbackSpeed,
                    scaleToUnits = (if (pal?.isPlaceholder == false) 1.95f else 1.15f) * playbackConfig.modelScaleMultiplier,
                    centerOrigin = Float3(0f, -1.0f, 0f),
                    position = Float3(0f, 0f, 0f),
                    rotation = Float3(0f, playbackConfig.modelYawDegrees, 0f),
                )
            }
        }
    }
}

private fun buildSceneViewEnvironment(
    engine: com.google.android.filament.Engine,
    profile: SceneLightingProfile,
): Environment {
    fun linearize(srgb: Float): Float {
        return if (srgb <= 0.04045f) srgb / 12.92f else Math.pow(((srgb + 0.055) / 1.055), 2.4).toFloat()
    }

    val skyR = ((profile.skyTopColorHex shr 16) and 0xFF) / 255f
    val skyG = ((profile.skyTopColorHex shr 8) and 0xFF) / 255f
    val skyB = (profile.skyTopColorHex and 0xFF) / 255f

    val botR = ((profile.skyBottomColorHex shr 16) and 0xFF) / 255f
    val botG = ((profile.skyBottomColorHex shr 8) and 0xFF) / 255f
    val botB = (profile.skyBottomColorHex and 0xFF) / 255f

    val shBands = FloatArray(27).apply {
        this[0] = (skyR + botR) * 0.45f
        this[1] = (skyG + botG) * 0.45f
        this[2] = (skyB + botB) * 0.45f
        this[3] = (skyR - botR) * 0.35f
        this[4] = (skyG - botG) * 0.35f
        this[5] = (skyB - botB) * 0.35f
        this[6] = 0.04f; this[7] = 0.04f; this[8] = 0.05f
    }

    val indirect = IndirectLight.Builder()
        .irradiance(3, shBands)
        .intensity(profile.indirectIntensity)
        .build(engine)

    val skybox = Skybox.Builder()
        .color(
            linearize(botR * 0.72f + skyR * 0.28f),
            linearize(botG * 0.72f + skyG * 0.28f),
            linearize(botB * 0.72f + skyB * 0.28f),
            1.0f,
        )
        .build(engine)

    return Environment(indirectLight = indirect, skybox = skybox)
}

private fun findFirstSurfaceView(view: View): SurfaceView? {
    if (view is SurfaceView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val found = findFirstSurfaceView(view.getChildAt(i))
            if (found != null) return found
        }
    }
    return null
}
