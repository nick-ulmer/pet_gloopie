package com.example.pet_gloopie.render

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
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
import com.example.pet_gloopie.model.CameraNavMode
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.ShaderVisualMode
import com.example.pet_gloopie.model.WorldStation
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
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
    navController: WorldNavigationController,
    cameraNavMode: CameraNavMode,
    isTimelineRecording: Boolean,
    cameraResetNonce: Int,
    onSurfaceReady: (SurfaceView?) -> Unit,
    onModelLoaded: (ModelDiagnostics, List<String>, List<Float>) -> Unit,
    onModelLoadError: (String, String) -> Unit,
    onTapPal: () -> Unit,
    onTapWorldStation: (WorldStation) -> Unit,
    onTapEmptyGround: (Float, Float) -> Unit,
    onNonLoopClipFinished: () -> Unit,
    onRecordFrameSample: (RecordedFrameSample) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val assetCatalog = remember(context) { AssetCatalog(context) }

    val latestPlayback by rememberUpdatedState(playbackConfig)
    val latestActionState by rememberUpdatedState(actionState)
    val latestPropPath by rememberUpdatedState(activePropAssetPath)
    val latestNavMode by rememberUpdatedState(cameraNavMode)
    val latestIsRecording by rememberUpdatedState(isTimelineRecording)
    val latestOnTapPal by rememberUpdatedState(onTapPal)
    val latestOnTapStation by rememberUpdatedState(onTapWorldStation)
    val latestOnTapGround by rememberUpdatedState(onTapEmptyGround)
    val latestOnClipFinished by rememberUpdatedState(onNonLoopClipFinished)
    val latestOnRecordSample by rememberUpdatedState(onRecordFrameSample)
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
            .targetPosition(0f, 0.25f, 0f)
            .orbitHomePosition(0.45f, 2.35f, 5.80f)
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
        var lastDragX = 0f
        var lastDragY = 0f
        var downTimeMs = 0L
        val currentEye = DoubleArray(3)
        val currentCenter = DoubleArray(3)
        val currentUp = DoubleArray(3)

        surfaceView.setOnTouchListener { _, event ->
            if (holder.isDestroyed) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastDragX = event.x
                    lastDragY = event.y
                    downTimeMs = System.currentTimeMillis()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (latestNavMode != CameraNavMode.ORBIT && event.pointerCount == 1) {
                        val dx = event.x - lastDragX
                        val dy = event.y - lastDragY
                        navController.applyLookDrag(dx, dy)
                    }
                    lastDragX = event.x
                    lastDragY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    val dt = System.currentTimeMillis() - downTimeMs
                    if (dx < 18f && dy < 18f && dt < 260L) {
                        val tapX = event.x
                        val tapY = event.y
                        val pickX = tapX.toInt().coerceIn(0, (surfaceView.width - 1).coerceAtLeast(0))
                        val pickY = (surfaceView.height - tapY.toInt()).coerceIn(0, (surfaceView.height - 1).coerceAtLeast(0))
                        view.pick(pickX, pickY, mainHandler) { result ->
                            if (holder.isDestroyed) return@pick
                            if (holder.isPalEntity(result.renderable)) {
                                navController.triggerHandReach()
                                latestOnTapPal()
                            } else {
                                val hit = navController.raycastGroundPlane(
                                    tapX = tapX,
                                    tapY = tapY,
                                    viewWidth = surfaceView.width,
                                    viewHeight = surfaceView.height,
                                    fovVerticalDeg = 42.0,
                                    eye = currentEye,
                                    center = currentCenter,
                                    up = currentUp,
                                )
                                if (hit != null) {
                                    val station = navController.findStationNear(hit.first, hit.second)
                                    if (station != null) {
                                        navController.triggerHandReach()
                                        latestOnTapStation(station)
                                    } else {
                                        navController.triggerHandReach()
                                        latestOnTapGround(hit.first, hit.second)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (latestNavMode == CameraNavMode.ORBIT) {
                gestureDetector.onTouchEvent(event)
            }
            true
        }

        val choreographer = Choreographer.getInstance()
        val frameCallback = object : Choreographer.FrameCallback {
            private var lastNanos = 0L

            override fun doFrame(frameTimeNanos: Long) {
                if (holder.isDestroyed) return
                choreographer.postFrameCallback(this)

                val dtSec = if (lastNanos == 0L) {
                    0f
                } else {
                    ((frameTimeNanos - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
                }
                lastNanos = frameTimeNanos

                navController.step(dtSec, latestNavMode)

                if (latestNavMode == CameraNavMode.ORBIT) {
                    manipulator.update(dtSec)
                    manipulator.getLookAt(currentEye, currentCenter, currentUp)
                } else {
                    navController.computeVisitorCamera(latestNavMode, currentEye, currentCenter, currentUp)
                }

                camera.lookAt(
                    currentEye[0], currentEye[1], currentEye[2],
                    currentCenter[0], currentCenter[1], currentCenter[2],
                    currentUp[0], currentUp[1], currentUp[2],
                )

                val sample = holder.tickFrame(
                    cfg = latestPlayback,
                    actionState = latestActionState,
                    navController = navController,
                    navMode = latestNavMode,
                    activePropPath = latestPropPath,
                    cameraEye = currentEye,
                    cameraCenter = currentCenter,
                    cameraUp = currentUp,
                    dtSec = dtSec,
                    captureSample = latestIsRecording,
                    onNonLoopFinished = { latestOnClipFinished() },
                )
                if (sample != null) {
                    latestOnRecordSample(sample)
                }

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

    // Reset camera cleanly when user taps Reset Camera
    LaunchedEffect(worldState.value, cameraResetNonce) {
        if (cameraResetNonce <= 0) return@LaunchedEffect
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        navController.resetVisitorPosition()
        runCatching { holder.manipulator.jumpToBookmark(holder.manipulator.homeBookmark) }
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

    // Toggle reference floor grid mesh in World
    LaunchedEffect(worldState.value, playbackConfig.showGrid) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        if (playbackConfig.showGrid) {
            runCatching {
                val buf = assetCatalog.readAssetBytes("placeholders/prop_grid_reference.glb")
                if (!holder.isDestroyed) holder.loadGrid(buf)
            }
        } else {
            holder.unloadGrid()
        }
    }

    // Load or unload 1P gray hands / 3P gray buddy avatar when CameraNavMode switches
    LaunchedEffect(worldState.value, cameraNavMode) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        when (cameraNavMode) {
            CameraNavMode.ORBIT -> holder.unloadAvatars()
            CameraNavMode.THIRD_PERSON -> {
                runCatching {
                    val buf = assetCatalog.readAssetBytes("placeholders/avatar_companion_placeholder.glb")
                    if (!holder.isDestroyed) holder.loadThirdPersonAvatar(buf)
                }
            }
            CameraNavMode.FIRST_PERSON -> {
                runCatching {
                    val buf = assetCatalog.readAssetBytes("placeholders/avatar_fp_hands_placeholder.glb")
                    if (!holder.isDestroyed) holder.loadFirstPersonHands(buf)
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

            val asset = holder.loadPal(buf, isRealModel = !targetPal.isPlaceholder)
            holder.shaderLib.captureOriginalMaterials(asset)
            val eyePath = assetCatalog.resolveEyeAtlasPath(targetPal.id)
            val eyeBmp = if (eyePath != null) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inPremultiplied = false }
                    context.assets.open(eyePath).use { BitmapFactory.decodeStream(it, null, opts) }
                }.getOrNull()
            } else {
                null
            }
            holder.shaderLib.installEyeAtlasMaterial(asset, eyeBmp)
            eyeBmp?.recycle()

            if (shaderMode != ShaderVisualMode.PBR_NATIVE) {
                holder.shaderLib.applyShaderMode(
                    asset = asset,
                    mode = shaderMode,
                    sunDirection = lightingProfile.sunDirection,
                    accentColorRgb = hexToRgbArray(targetPal.accentHex),
                )
            }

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
            android.util.Log.d(
                "GloopieAnimFlow",
                "PetWorld loaded pal=${targetPal.id} clips=${names.size} joints=${diag.jointCount}",
            )
            latestOnModelLoaded(diag, names, durations)
        }.onFailure { err ->
            android.util.Log.e("GloopieAnimFlow", "PetWorld loadPal FAILED for ${targetPal.id}", err)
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
        if (shaderMode == ShaderVisualMode.PBR_NATIVE) return@LaunchedEffect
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
    private var gridAsset: FilamentAsset? = null
    private var companionAvatarAsset: FilamentAsset? = null
    private var fpHandsAsset: FilamentAsset? = null
    private var propAssetLabel: String = ""
    private var isRealPalModel: Boolean = false

    private var palEntitySet = emptySet<Int>()
    private var propClockSec = 0f
    private var currentClipIndex = 0
    private var currentClipTimeSec = 0f
    private var previousClipIndex = -1
    private var previousClipTimeSec = 0f
    private var crossFadeElapsedSec = 0f
    private var worldClockSec = 0f
    private var recordClockSec = 0f
    private var finishedNotifiedForCurrentPlay = false

    fun markDestroyed() {
        isDestroyed = true
    }

    fun isPalEntity(entity: Int): Boolean = entity != 0 && entity in palEntitySet

    fun loadGrid(buffer: java.nio.Buffer) {
        unloadGrid()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        gridAsset = asset
    }

    fun unloadGrid() {
        gridAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            gridAsset = null
        }
    }

    fun loadThirdPersonAvatar(buffer: java.nio.Buffer) {
        unloadAvatars()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        companionAvatarAsset = asset
    }

    fun loadFirstPersonHands(buffer: java.nio.Buffer) {
        unloadAvatars()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        fpHandsAsset = asset
    }

    fun unloadAvatars() {
        companionAvatarAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            companionAvatarAsset = null
        }
        fpHandsAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            fpHandsAsset = null
        }
    }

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

    fun loadPal(buffer: java.nio.Buffer, isRealModel: Boolean): FilamentAsset {
        unloadPal()
        val asset = assetLoader.createAsset(buffer)
            ?: throw IllegalStateException("gltfio could not parse Pal .glb")
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        palAsset = asset
        isRealPalModel = isRealModel
        palEntitySet = asset.renderableEntities.toSet()

        val anim = asset.instance.animator
        val idleIdx = (0 until anim.animationCount).firstOrNull {
            anim.getAnimationName(it).contains("idle", ignoreCase = true)
        } ?: 0
        currentClipIndex = idleIdx
        currentClipTimeSec = 0f
        if (anim.animationCount > 0) {
            anim.applyAnimation(idleIdx, 0f)
            anim.updateBoneMatrices()
        }
        previousClipIndex = -1
        crossFadeElapsedSec = 0f
        finishedNotifiedForCurrentPlay = false
        return asset
    }

    fun unloadPal() {
        shaderLib.restoreOriginalMaterials(palAsset)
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
        unloadAvatars()
        unloadGrid()
        unloadProp()
        unloadPal()
        unloadEnvironment()
    }

    fun tickFrame(
        cfg: PlaybackConfig,
        actionState: PetActionState,
        navController: WorldNavigationController,
        navMode: CameraNavMode,
        activePropPath: String?,
        cameraEye: DoubleArray,
        cameraCenter: DoubleArray,
        cameraUp: DoubleArray,
        dtSec: Float,
        captureSample: Boolean,
        onNonLoopFinished: () -> Unit,
    ): RecordedFrameSample? {
        if (isDestroyed) return null
        worldClockSec += dtSec
        if (captureSample) {
            recordClockSec += dtSec
        } else {
            recordClockSec = 0f
        }
        val tm = engine.transformManager

        val isCushion = propAssetLabel.contains("cushion", ignoreCase = true)
        val isBed = propAssetLabel.contains("bed", ignoreCase = true)
        val isCake = propAssetLabel.contains("cake", ignoreCase = true)
        val isSphere = propAssetLabel.contains("pal_sphere", ignoreCase = true) || propAssetLabel.contains("ball", ignoreCase = true)
        val isSponge = propAssetLabel.contains("sponge", ignoreCase = true)

        var palWorldX = navController.palX
        var palWorldY = 0f
        var palWorldZ = navController.palZ
        var palYaw = if (cfg.autoTurntable) (worldClockSec * 32f) % 360f else navController.palYawDeg
        var crossFadeAlpha = 1.0f
        var eyeU = 0f
        var eyeV = 0f

        // Update Pal world position & skeletal animation
        palAsset?.let { asset ->
            palWorldY = when {
                !isRealPalModel -> if (propAsset != null && (isCushion || isBed)) 0.16f else 0f
                propAsset != null && isBed -> 0.36f
                propAsset != null && isCushion -> 0.28f
                actionState == PetActionState.SLEEP -> 0.24f
                else -> 0.22f
            }

            if (cfg.modelYawDegrees != 0f && !navController.palWalkingToTarget && !cfg.autoTurntable) {
                palYaw = cfg.modelYawDegrees
            }

            val rootInst = tm.getInstance(asset.root)
            if (rootInst != 0) {
                val transform = FilamentLightingHelper.buildNormalizedGroundTransform(
                    asset = asset,
                    targetExtentMeters = 1.08f * cfg.modelScaleMultiplier,
                    worldOffsetX = palWorldX,
                    worldOffsetY = palWorldY,
                    worldOffsetZ = palWorldZ,
                    yawDegrees = palYaw,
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
                    finishedNotifiedForCurrentPlay = false
                }

                val duration = animator.getAnimationDuration(currentClipIndex).coerceAtLeast(0.05f)
                val scrub = cfg.manualNormalizedTime
                if (scrub != null) {
                    currentClipTimeSec = scrub * duration
                    finishedNotifiedForCurrentPlay = false
                } else if (cfg.isPlaying) {
                    currentClipTimeSec += dtSec * cfg.playbackSpeed
                    if (cfg.loopEnabled) {
                        currentClipTimeSec %= duration
                        finishedNotifiedForCurrentPlay = false
                    } else if (currentClipTimeSec >= duration) {
                        currentClipTimeSec = duration
                        if (!finishedNotifiedForCurrentPlay) {
                            finishedNotifiedForCurrentPlay = true
                            android.util.Log.d(
                                "GloopieAnimFlow",
                                "Non-loop clip finished idx=$currentClipIndex dur=$duration loop=${cfg.loopEnabled}",
                            )
                            onNonLoopFinished()
                        }
                    }
                }

                animator.applyAnimation(currentClipIndex, currentClipTimeSec)

                if (previousClipIndex in 0 until count && cfg.crossFadeDurationSec > 0.01f) {
                    crossFadeElapsedSec += dtSec
                    if (crossFadeElapsedSec < cfg.crossFadeDurationSec) {
                        crossFadeAlpha = (crossFadeElapsedSec / cfg.crossFadeDurationSec).coerceIn(0f, 1f)
                        animator.applyCrossFade(previousClipIndex, previousClipTimeSec, crossFadeAlpha)
                    } else {
                        previousClipIndex = -1
                    }
                }

                animator.updateBoneMatrices()
            }

            val (uOff, vOff) = FilamentLightingHelper.resolveEyeExpressionOffset(
                actionState = actionState,
                overrideExpression = cfg.eyeExpression,
                autoBlinkEnabled = cfg.autoBlinkEnabled,
                clockSec = worldClockSec,
            )
            eyeU = uOff
            eyeV = vOff
            shaderLib.updateEyeAtlasOffset(uOff, vOff)
            FilamentLightingHelper.applyMorphWeights(engine, asset, cfg.morphWeights)
        }

        // Update 3D care prop relative to Gloopie's current position
        var outPropX = palWorldX
        var outPropY = 0f
        var outPropZ = palWorldZ
        var outPropYaw = 0f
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
                val grounded = isCushion || isBed
                val bob = if (grounded) 0f else abs(sin(worldClockSec * 4.2f)) * 0.12f
                outPropYaw = if (grounded) 18f else if (isSphere) 0f else (worldClockSec * 70f) % 360f
                outPropX = palWorldX + when {
                    grounded -> 0.0f
                    isSponge -> -0.52f
                    isSphere -> 0.64f
                    else -> 0.56f
                }
                outPropY = if (grounded) 0.0f else bob
                outPropZ = palWorldZ + when {
                    grounded -> 0.04f
                    isSponge -> 0.52f
                    else -> 0.56f
                }
                val transform = FilamentLightingHelper.buildNormalizedGroundTransform(
                    asset = prop,
                    targetExtentMeters = when {
                        isBed -> 1.35f
                        isCushion -> 0.96f
                        isCake -> 0.44f
                        isSphere -> 0.25f
                        else -> 0.30f
                    },
                    worldOffsetX = outPropX,
                    worldOffsetY = outPropY,
                    worldOffsetZ = outPropZ,
                    yawDegrees = outPropYaw,
                )
                tm.setTransform(rootInst, transform)
            }
        }

        // Update 3P Gray Companion Avatar or 1P Foreground Gray Hands
        companionAvatarAsset?.let { av ->
            if (navMode == CameraNavMode.THIRD_PERSON) {
                val rootInst = tm.getInstance(av.root)
                if (rootInst != 0) {
                    val walkBob = if (kotlin.math.hypot(navController.moveInputX, navController.moveInputY) > 0.05f) {
                        abs(sin(navController.walkBobClockSec)) * 0.06f
                    } else 0f
                    val reachShift = if (navController.handReachTimerSec > 0f) 0.14f else 0f
                    val yawDeg = Math.toDegrees(navController.playerYawRad.toDouble()).toFloat()
                    val m = FilamentLightingHelper.buildNormalizedGroundTransform(
                        asset = av,
                        targetExtentMeters = 1.25f,
                        worldOffsetX = navController.playerX + kotlin.math.sin(navController.playerYawRad) * reachShift,
                        worldOffsetY = walkBob,
                        worldOffsetZ = navController.playerZ + kotlin.math.cos(navController.playerYawRad) * reachShift,
                        yawDegrees = yawDeg,
                    )
                    tm.setTransform(rootInst, m)
                }
            }
        }

        fpHandsAsset?.let { hands ->
            if (navMode == CameraNavMode.FIRST_PERSON) {
                val rootInst = tm.getInstance(hands.root)
                if (rootInst != 0) {
                    val walkBob = if (kotlin.math.hypot(navController.moveInputX, navController.moveInputY) > 0.05f) {
                        sin(navController.walkBobClockSec) * 0.025f
                    } else sin(worldClockSec * 2.2f) * 0.008f
                    val reachFwd = if (navController.handReachTimerSec > 0f) {
                        sin((navController.handReachTimerSec / 0.55f) * Math.PI).toFloat() * 0.24f
                    } else 0f

                    val m = FloatArray(16)
                    Matrix.setIdentityM(m, 0)
                    Matrix.translateM(
                        m, 0,
                        navController.playerX,
                        1.02f + walkBob,
                        navController.playerZ,
                    )
                    Matrix.rotateM(m, 0, Math.toDegrees(navController.playerYawRad.toDouble()).toFloat() + 180f, 0f, 1f, 0f)
                    Matrix.rotateM(m, 0, -Math.toDegrees(navController.lookPitchRad.toDouble()).toFloat() * 0.72f, 1f, 0f, 0f)
                    Matrix.translateM(m, 0, 0f, -0.10f, -0.18f - reachFwd)
                    Matrix.scaleM(m, 0, 0.22f, 0.45f, 1.0f)
                    tm.setTransform(rootInst, m)
                }
            }
        }

        if (!captureSample) return null
        return RecordedFrameSample(
            timeSec = recordClockSec,
            palX = palWorldX,
            palY = palWorldY,
            palZ = palWorldZ,
            palYawDeg = palYaw,
            clipIndex = currentClipIndex,
            clipTimeSec = currentClipTimeSec,
            prevClipIndex = previousClipIndex,
            prevClipTimeSec = previousClipTimeSec,
            crossFadeAlpha = crossFadeAlpha,
            eyeUOffset = eyeU,
            eyeVOffset = eyeV,
            propAssetPath = activePropPath,
            propX = outPropX,
            propY = outPropY,
            propZ = outPropZ,
            propYawDeg = outPropYaw,
            propClipTimeSec = propClockSec,
            cameraEye = floatArrayOf(cameraEye[0].toFloat(), cameraEye[1].toFloat(), cameraEye[2].toFloat()),
            cameraCenter = floatArrayOf(cameraCenter[0].toFloat(), cameraCenter[1].toFloat(), cameraCenter[2].toFloat()),
            cameraUp = floatArrayOf(cameraUp[0].toFloat(), cameraUp[1].toFloat(), cameraUp[2].toFloat()),
        )
    }
}
