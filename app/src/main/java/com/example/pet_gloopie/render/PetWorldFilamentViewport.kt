package com.example.pet_gloopie.render

import android.annotation.SuppressLint
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.ShaderVisualMode
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.GestureDetector
import com.google.android.filament.utils.Manipulator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * **Prototype 1: Interactive Pet World Diorama (Full Custom Multi-Asset Filament Pipeline)**.
 *
 * Unlike `ModelViewer` (which is built around inspecting a single glTF asset at a time), this
 * viewport manages the complete low-level Filament pipeline directly:
 * - [Engine], [Renderer], [Scene], [View], [Camera], [SwapChain], [UiHelper], [DisplayHelper]
 * - [AssetLoader] + [ResourceLoader] + [UbershaderProvider] loading up to **three simultaneous `.glb`s**:
 *   1. Scenic Environment diorama (`Sunny Meadow`, `Coral Cove`, or `Clean Studio`)
 *   2. Active Pal character (`Gloopie`, `Gloopie Primo`, or user-imported `.glb`), normalized to `1.15m`
 *      standing cleanly on `y = 0`
 *   3. Transient interactive 3D care prop (`Aqua Berry` when feeding, `Beach Ball` when playing)
 * - Smooth `Animator.applyCrossFade(...)` transitions, gentle autonomous roaming when in
 *   [PetActionState.WALK], playful bounce on reactions, and GPU `View.pick(...)` tap-to-pet!
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun PetWorldFilamentViewport(
    modifier: Modifier = Modifier,
    pal: PalAssetOption?,
    environment: EnvironmentOption?,
    activePropAssetPath: String?,
    actionState: PetActionState,
    playbackConfig: PlaybackConfig,
    shaderMode: ShaderVisualMode,
    lightingProfile: SceneLightingProfile,
    onSurfaceReady: (SurfaceView?) -> Unit,
    onModelLoaded: (ModelDiagnostics, List<String>, List<Float>) -> Unit,
    onModelLoadError: (String, String) -> Unit,
    onTapPal: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val assetCatalog = remember(context) { AssetCatalog(context) }

    val latestPlayback by rememberUpdatedState(playbackConfig)
    val latestActionState by rememberUpdatedState(actionState)
    val latestOnTapPal by rememberUpdatedState(onTapPal)
    val latestOnModelLoaded by rememberUpdatedState(onModelLoaded)
    val latestOnModelError by rememberUpdatedState(onModelLoadError)

    val worldState = remember { mutableStateOf<PetWorldEngineHolder?>(null) }

    DisposableEffect(Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        val surfaceView = SurfaceView(context)
        val engine = Engine.create()
        val renderer = engine.createRenderer()
        val scene = engine.createScene()
        val view = engine.createView()
        val cameraEntity = engine.entityManager.create()
        val camera = engine.createCamera(cameraEntity)

        view.scene = scene
        view.camera = camera
        FilamentLightingHelper.configureMobileView(view)

        val materialProvider = UbershaderProvider(engine)
        val assetLoader = AssetLoader(engine, materialProvider, EntityManager.get())
        val resourceLoader = ResourceLoader(engine)
        val lightRig = FilamentLightingHelper.SceneRig(engine, scene)
        val shaderLib = FilamentShaderLibrary(engine)

        // Portrait-tuned orbit camera: slightly pulled back and aimed lower in world space
        // so Gloopie and the diorama sit in the clear upper-middle area above the bottom HUD.
        val manipulator = Manipulator.Builder()
            .targetPosition(0f, -0.10f, 0f)
            .orbitHomePosition(0.45f, 1.85f, 5.20f)
            .orbitSpeed(0.008f, 0.008f)
            .zoomSpeed(0.04f)
            .build(Manipulator.Mode.ORBIT)

        val gestureDetector = GestureDetector(surfaceView, manipulator)

        val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
            isOpaque = true
        }
        val displayHelper = DisplayHelper(context)
        var swapChain: SwapChain? = null
        var isDisposed = false

        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                if (isDisposed) return
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface)
                displayHelper.attach(renderer, surfaceView.display)
            }

            override fun onDetachedFromSurface() {
                displayHelper.detach()
                swapChain?.let {
                    if (!isDisposed) {
                        engine.destroySwapChain(it)
                        engine.flushAndWait()
                    }
                    swapChain = null
                }
            }

            override fun onResized(width: Int, height: Int) {
                if (isDisposed) return
                view.viewport = Viewport(0, 0, width, height)
                manipulator.setViewport(width, height)
                val aspect = width.toDouble() / height.coerceAtLeast(1).toDouble()
                camera.setProjection(42.0, aspect, 0.08, 120.0, Camera.Fov.VERTICAL)
            }
        }
        uiHelper.attachTo(surfaceView)

        val holder = PetWorldEngineHolder(
            surfaceView = surfaceView,
            engine = engine,
            renderer = renderer,
            scene = scene,
            view = view,
            camera = camera,
            manipulator = manipulator,
            assetLoader = assetLoader,
            resourceLoader = resourceLoader,
            lightRig = lightRig,
            shaderLib = shaderLib,
        )
        worldState.value = holder
        onSurfaceReady(surfaceView)

        var downX = 0f
        var downY = 0f
        var downTimeMs = 0L

        surfaceView.setOnTouchListener { _, event ->
            if (holder.isDestroyed) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTimeMs = System.currentTimeMillis()
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    val dt = System.currentTimeMillis() - downTimeMs
                    if (dx < 18f && dy < 18f && dt < 260L) {
                        val pickX = event.x.toInt().coerceIn(0, (surfaceView.width - 1).coerceAtLeast(0))
                        val pickY = (surfaceView.height - event.y.toInt()).coerceIn(0, (surfaceView.height - 1).coerceAtLeast(0))
                        view.pick(pickX, pickY, mainHandler) { result ->
                            if (!holder.isDestroyed && holder.isPalEntity(result.renderable)) {
                                latestOnTapPal()
                            }
                        }
                    }
                }
            }
            gestureDetector.onTouchEvent(event)
            true
        }

        val choreographer = Choreographer.getInstance()
        val frameCallback = object : Choreographer.FrameCallback {
            private var lastNanos = 0L
            private val eye = DoubleArray(3)
            private val center = DoubleArray(3)
            private val up = DoubleArray(3)

            override fun doFrame(frameTimeNanos: Long) {
                if (holder.isDestroyed) return
                choreographer.postFrameCallback(this)

                val dtSec = if (lastNanos == 0L) {
                    0f
                } else {
                    ((frameTimeNanos - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
                }
                lastNanos = frameTimeNanos

                manipulator.update(dtSec)
                manipulator.getLookAt(eye, center, up)
                camera.lookAt(
                    eye[0], eye[1], eye[2],
                    center[0], center[1], center[2],
                    up[0], up[1], up[2],
                )

                holder.tickFrame(latestPlayback, latestActionState, dtSec)

                val sc = swapChain ?: return
                if (uiHelper.isReadyToRender && renderer.beginFrame(sc, frameTimeNanos)) {
                    renderer.render(view)
                    renderer.endFrame()
                }
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            if (holder.isDestroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> choreographer.postFrameCallback(frameCallback)
                Lifecycle.Event.ON_PAUSE -> choreographer.removeFrameCallback(frameCallback)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            choreographer.postFrameCallback(frameCallback)
        }

        onDispose {
            onSurfaceReady(null)
            holder.markDestroyed()
            lifecycleOwner.lifecycle.removeObserver(observer)
            choreographer.removeFrameCallback(frameCallback)
            surfaceView.setOnTouchListener(null)

            // Detach display/swapchain first while engine is still live, then flush GPU queue
            uiHelper.detach()
            displayHelper.detach()
            swapChain?.let { engine.destroySwapChain(it) }
            swapChain = null
            isDisposed = true
            engine.flushAndWait()

            holder.clearAllAssets()
            shaderLib.destroy()
            lightRig.destroy()
            resourceLoader.destroy()
            assetLoader.destroy()
            materialProvider.destroyMaterials()
            materialProvider.destroy()

            engine.destroyCameraComponent(cameraEntity)
            engine.entityManager.destroy(cameraEntity)
            engine.destroyView(view)
            engine.destroyScene(scene)
            engine.destroyRenderer(renderer)
            engine.destroy()
            worldState.value = null
        }
    }

    // Apply day/night lighting profile changes
    LaunchedEffect(worldState.value, lightingProfile) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        holder.lightRig.applyProfile(lightingProfile)
    }

    // Swap environment diorama .glb whenever environment changes
    LaunchedEffect(worldState.value, environment?.id, environment?.glbAssetPath) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val envPath = environment?.glbAssetPath
        if (envPath == null) {
            holder.unloadEnvironment()
        } else {
            runCatching {
                val buf = assetCatalog.readAssetBytes(envPath)
                if (!holder.isDestroyed) {
                    holder.loadEnvironment(buf)
                }
            }
        }
    }

    // Swap Pal .glb whenever selected Pal changes
    LaunchedEffect(worldState.value, pal?.id, pal?.localFilePath, pal?.assetPath) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val targetPal = pal ?: return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        runCatching {
            val buf = assetCatalog.readPalGlbBytes(targetPal)
            if (holder.isDestroyed) return@LaunchedEffect

            val asset = holder.loadPal(buf)
            holder.shaderLib.captureOriginalMaterials(asset)
            holder.shaderLib.applyShaderMode(
                asset = asset,
                mode = shaderMode,
                sunDirection = lightingProfile.sunDirection,
                accentColorRgb = hexToRgbArray(targetPal.accentHex),
            )

            val anim = asset.instance.animator
            val names = (0 until anim.animationCount).map { idx ->
                anim.getAnimationName(idx).ifBlank { "Clip_${idx + 1}" }
            }
            val durations = (0 until anim.animationCount).map { idx ->
                anim.getAnimationDuration(idx)
            }
            val diag = FilamentLightingHelper.extractDiagnostics(
                pal = targetPal,
                asset = asset,
                engine = holder.engine,
                loadDurationMs = System.currentTimeMillis() - t0,
            )
            latestOnModelLoaded(diag, names, durations)
        }.onFailure { err ->
            if (!holder.isDestroyed) {
                latestOnModelError(targetPal.displayName, err.message ?: "Failed to load Pal .glb")
            }
        }
    }

    // Load or unload transient 3D prop (Aqua Berry, Beach Ball, Nap Cushion, or Bubble Sponge)
    LaunchedEffect(worldState.value, activePropAssetPath) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        if (activePropAssetPath == null) {
            holder.unloadProp()
        } else {
            val resolvedPath = assetCatalog.resolvePropAssetPath(activePropAssetPath)
            runCatching {
                val buf = assetCatalog.readAssetBytes(resolvedPath)
                if (!holder.isDestroyed) {
                    holder.loadProp(buf, resolvedPath)
                }
            }
        }
    }

    // Update Pal shader preset without reloading the .glb
    LaunchedEffect(worldState.value, shaderMode, lightingProfile, pal?.id) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val palAsset = holder.palAsset ?: return@LaunchedEffect
        val targetPal = pal ?: return@LaunchedEffect
        holder.shaderLib.applyShaderMode(
            asset = palAsset,
            mode = shaderMode,
            sunDirection = lightingProfile.sunDirection,
            accentColorRgb = hexToRgbArray(targetPal.accentHex),
        )
    }

    val view = worldState.value?.surfaceView
    if (view != null) {
        AndroidView(
            modifier = modifier,
            factory = { view },
        )
    }
}

private class PetWorldEngineHolder(
    val surfaceView: SurfaceView,
    val engine: Engine,
    val renderer: Renderer,
    val scene: Scene,
    val view: View,
    val camera: Camera,
    val manipulator: Manipulator,
    val assetLoader: AssetLoader,
    val resourceLoader: ResourceLoader,
    val lightRig: FilamentLightingHelper.SceneRig,
    val shaderLib: FilamentShaderLibrary,
) {
    var isDestroyed: Boolean = false
        private set

    var palAsset: FilamentAsset? = null
        private set
    private var envAsset: FilamentAsset? = null
    private var propAsset: FilamentAsset? = null
    private var propAssetLabel: String = ""

    private var palEntitySet = emptySet<Int>()
    private var eyeMaterialInstance: MaterialInstance? = null
    private var propClockSec = 0f
    private var currentClipIndex = 0
    private var currentClipTimeSec = 0f
    private var previousClipIndex = -1
    private var previousClipTimeSec = 0f
    private var crossFadeElapsedSec = 0f
    private var worldClockSec = 0f

    fun markDestroyed() {
        isDestroyed = true
    }

    fun isPalEntity(entity: Int): Boolean = entity != 0 && entity in palEntitySet

    fun loadEnvironment(buffer: java.nio.Buffer) {
        unloadEnvironment()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)

        // Position environment stage so the center grass/sand surface sits right at y = 0.0
        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            val m = FloatArray(16)
            Matrix.setIdentityM(m, 0)
            tm.setTransform(rootInst, m)
        }
        envAsset = asset
    }

    fun unloadEnvironment() {
        envAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            envAsset = null
        }
    }

    fun loadPal(buffer: java.nio.Buffer): FilamentAsset {
        unloadPal()
        val asset = assetLoader.createAsset(buffer)
            ?: throw IllegalStateException("gltfio could not parse Pal .glb")
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        palAsset = asset
        palEntitySet = asset.renderableEntities.toSet()
        eyeMaterialInstance = FilamentLightingHelper.findEyeMaterialInstance(asset)

        currentClipIndex = 0
        currentClipTimeSec = 0f
        previousClipIndex = -1
        crossFadeElapsedSec = 0f
        return asset
    }

    fun unloadPal() {
        shaderLib.clearCapturedMaterials()
        eyeMaterialInstance = null
        palAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            palAsset = null
            palEntitySet = emptySet()
        }
    }

    fun loadProp(buffer: java.nio.Buffer, label: String = "") {
        unloadProp()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        propAsset = asset
        propAssetLabel = label
        propClockSec = 0f
    }

    fun unloadProp() {
        propAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            propAsset = null
            propAssetLabel = ""
        }
    }

    fun clearAllAssets() {
        unloadProp()
        unloadPal()
        unloadEnvironment()
    }

    fun tickFrame(
        cfg: PlaybackConfig,
        actionState: PetActionState,
        dtSec: Float,
    ) {
        if (isDestroyed) return
        worldClockSec += dtSec
        val tm = engine.transformManager

        // Update Pal world position & skeletal animation
        palAsset?.let { asset ->
            var offsetX = 0f
            val restingOnCushion = propAsset != null && (
                propAssetLabel.contains("cushion", ignoreCase = true) ||
                    propAssetLabel.contains("bed", ignoreCase = true)
                )
            val offsetY = if (restingOnCushion) 0.16f else 0f
            var offsetZ = 0f
            var yawDeg = cfg.modelYawDegrees

            if (cfg.autoTurntable) {
                yawDeg = (worldClockSec * 32f) % 360f
            } else if (actionState == PetActionState.WALK) {
                // Gentle circular stroll around the diorama center pad
                val orbitAngle = worldClockSec * 0.85f
                val radius = 0.55f
                offsetX = cos(orbitAngle) * radius
                offsetZ = sin(orbitAngle) * radius
                // Face tangent direction of travel (+Z forward model)
                yawDeg = -Math.toDegrees(orbitAngle.toDouble()).toFloat()
            }

            val rootInst = tm.getInstance(asset.root)
            if (rootInst != 0) {
                val transform = FilamentLightingHelper.buildNormalizedGroundTransform(
                    asset = asset,
                    targetExtentMeters = 1.08f * cfg.modelScaleMultiplier,
                    worldOffsetX = offsetX,
                    worldOffsetY = offsetY,
                    worldOffsetZ = offsetZ,
                    yawDegrees = yawDeg,
                    preferVerticalSpan = true,
                )
                tm.setTransform(rootInst, transform)
            }

            val animator = asset.instance.animator
            val count = animator.animationCount
            if (count > 0) {
                val safeIndex = cfg.selectedClipIndex.coerceIn(0, count - 1)
                if (safeIndex != currentClipIndex) {
                    previousClipIndex = currentClipIndex
                    previousClipTimeSec = currentClipTimeSec
                    currentClipIndex = safeIndex
                    currentClipTimeSec = 0f
                    crossFadeElapsedSec = 0f
                }

                val duration = animator.getAnimationDuration(currentClipIndex).coerceAtLeast(0.05f)
                val scrub = cfg.manualNormalizedTime
                if (scrub != null) {
                    currentClipTimeSec = scrub * duration
                } else if (cfg.isPlaying) {
                    currentClipTimeSec += dtSec * cfg.playbackSpeed
                    if (cfg.loopEnabled) {
                        currentClipTimeSec %= duration
                    } else if (currentClipTimeSec > duration) {
                        currentClipTimeSec = duration
                    }
                }

                animator.applyAnimation(currentClipIndex, currentClipTimeSec)

                if (previousClipIndex in 0 until count && cfg.crossFadeDurationSec > 0.01f) {
                    crossFadeElapsedSec += dtSec
                    if (crossFadeElapsedSec < cfg.crossFadeDurationSec) {
                        val alpha = (crossFadeElapsedSec / cfg.crossFadeDurationSec).coerceIn(0f, 1f)
                        animator.applyCrossFade(previousClipIndex, previousClipTimeSec, alpha)
                    } else {
                        previousClipIndex = -1
                    }
                }

                animator.updateBoneMatrices()
            }
            FilamentLightingHelper.applyMorphWeights(engine, asset, cfg.morphWeights)
            FilamentLightingHelper.applyEyeAtlasExpression(
                eyeInstance = eyeMaterialInstance,
                actionState = actionState,
                clockSec = worldClockSec,
            )
        }

        // Position active 3D care prop appropriately (grounded cozy cushion vs bobbing toys/snacks)
        propAsset?.let { prop ->
            val propAnim = prop.instance.animator
            if (propAnim.animationCount > 0) {
                propClockSec += dtSec
                val propDur = propAnim.getAnimationDuration(0).coerceAtLeast(0.1f)
                propAnim.applyAnimation(0, propClockSec % propDur)
                propAnim.updateBoneMatrices()
            }
            val rootInst = tm.getInstance(prop.root)
            if (rootInst != 0) {
                val isCushion = propAssetLabel.contains("cushion", ignoreCase = true)
                val isBed = propAssetLabel.contains("bed", ignoreCase = true)
                val isSphere = propAssetLabel.contains("pal_sphere", ignoreCase = true)
                val isSponge = propAssetLabel.contains("sponge", ignoreCase = true)
                val grounded = isCushion || isBed
                val bob = if (grounded) 0f else abs(sin(worldClockSec * 4.5f)) * 0.14f
                val spin = if (grounded) 18f else if (isSphere) 0f else (worldClockSec * 90f) % 360f
                val transform = FilamentLightingHelper.buildNormalizedGroundTransform(
                    asset = prop,
                    targetExtentMeters = when {
                        isCushion || isBed -> 0.96f
                        isSphere -> 0.25f
                        else -> 0.30f
                    },
                    worldOffsetX = when {
                        grounded -> 0.0f
                        isSponge -> -0.52f
                        isSphere -> 0.62f
                        else -> 0.54f
                    },
                    worldOffsetY = if (grounded) 0.0f else bob,
                    worldOffsetZ = when {
                        grounded -> 0.06f
                        isSponge -> 0.54f
                        else -> 0.56f
                    },
                    yawDegrees = spin,
                )
                tm.setTransform(rootInst, transform)
            }
        }
    }
}
