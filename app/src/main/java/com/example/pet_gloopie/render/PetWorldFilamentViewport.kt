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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.pet_gloopie.animation.PoseAndGlbParser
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
import com.example.pet_gloopie.model.WorldItemKind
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
import java.util.EnumMap
import java.util.EnumSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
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
    moodStat: Float = 80f,
    energyStat: Float = 80f,
    headLookEnabled: Boolean = true,
    studioRimLight: Boolean = false,
    activeCustomAnimation: PoseAndGlbParser.ParsedGlbAnimation? = null,
    isTimelineRecording: Boolean,
    cameraResetNonce: Int,
    onSurfaceReady: (SurfaceView?) -> Unit,
    onFrameSampleProviderReady: ((() -> RecordedFrameSample?)?) -> Unit = {},
    onModelLoaded: (ModelDiagnostics, List<String>, List<Float>) -> Unit,
    onModelLoadError: (String, String) -> Unit,
    onTapPal: () -> Unit,
    onTapWorldStation: (WorldStation) -> Unit,
    onTapWorldItem: (WorldItemKind) -> Unit,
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
    val latestMoodStat by rememberUpdatedState(moodStat)
    val latestEnergyStat by rememberUpdatedState(energyStat)
    val latestHeadLook by rememberUpdatedState(headLookEnabled)
    val latestCustomAnim by rememberUpdatedState(activeCustomAnimation)
    val latestIsRecording by rememberUpdatedState(isTimelineRecording)
    val latestOnTapPal by rememberUpdatedState(onTapPal)
    val latestOnTapStation by rememberUpdatedState(onTapWorldStation)
    val latestOnTapWorldItem by rememberUpdatedState(onTapWorldItem)
    val latestOnTapGround by rememberUpdatedState(onTapEmptyGround)
    val latestOnClipFinished by rememberUpdatedState(onNonLoopClipFinished)
    val latestOnRecordSample by rememberUpdatedState(onRecordFrameSample)
    val latestOnModelLoaded by rememberUpdatedState(onModelLoaded)
    val latestOnModelError by rememberUpdatedState(onModelLoadError)
    val latestExpectsEnv by rememberUpdatedState(environment?.glbAssetPath != null)

    val worldState = remember { mutableStateOf<PetWorldEngineHolder?>(null) }
    var isFirstSceneReady by remember { mutableStateOf(false) }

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
        lightRig.applyProfile(lightingProfile)
        lightRig.setStudioRimEnabled(studioRimLight)
        val shaderLib = FilamentShaderLibrary(engine)
        updateSkyClearOptions(renderer, lightingProfile)

        // Portrait-tuned orbit camera: slightly pulled back and aimed lower in world space
        // so Gloopie and the diorama sit in the clear upper-middle area above the bottom HUD.
        val manipulator = Manipulator.Builder()
            .targetPosition(0f, 0.25f, 0f)
            .orbitHomePosition(0.25f, 2.65f, 6.95f)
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
                camera.setProjection(46.0, aspect, 0.08, 120.0, Camera.Fov.VERTICAL)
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
        onFrameSampleProviderReady {
            if (holder.isDestroyed) null else holder.captureLatestSnapshotSample(latestPlayback, latestPropPath)
        }

        var downX = 0f
        var downY = 0f
        var lastDragX = 0f
        var lastDragY = 0f
        var downTimeMs = 0L
        val currentEye = DoubleArray(3)
        val currentCenter = DoubleArray(3)
        val currentUp = DoubleArray(3)

        fun performViewportTap(tapX: Float, tapY: Float) {
            if (holder.isDestroyed || surfaceView.width <= 0 || surfaceView.height <= 0) return
            val pickX = tapX.toInt().coerceIn(0, (surfaceView.width - 1).coerceAtLeast(0))
            val pickY = (surfaceView.height - tapY.toInt()).coerceIn(0, (surfaceView.height - 1).coerceAtLeast(0))
            view.pick(pickX, pickY, mainHandler) { result ->
                if (holder.isDestroyed) return@pick
                val pickedItem = holder.findPickedWorldItem(result.renderable)
                val pickedStation = holder.findPickedStation(result.renderable)
                when {
                    pickedItem != null && !navController.isCarryingPal && navController.isWorldItemAvailableOnGround(pickedItem) -> {
                        navController.triggerHandReach()
                        latestOnTapWorldItem(pickedItem)
                    }
                    holder.isPalEntity(result.renderable) -> {
                        navController.triggerHandReach()
                        latestOnTapPal()
                    }
                    pickedStation != null -> {
                        navController.triggerHandReach()
                        latestOnTapStation(pickedStation)
                    }
                    else -> {
                        val hit = navController.raycastGroundPlane(
                            tapX = tapX,
                            tapY = tapY,
                            viewWidth = surfaceView.width,
                            viewHeight = surfaceView.height,
                            fovVerticalDeg = 46.0,
                            eye = currentEye,
                            center = currentCenter,
                            up = currentUp,
                        )
                        if (hit != null) {
                            val nearItem = if (!navController.isCarryingPal) {
                                navController.findWorldItemNear(hit.first, hit.second)
                            } else {
                                null
                            }
                            val nearStation = navController.findStationNear(hit.first, hit.second)
                            when {
                                nearItem != null -> {
                                    navController.triggerHandReach()
                                    latestOnTapWorldItem(nearItem)
                                }
                                nearStation != null -> {
                                    navController.triggerHandReach()
                                    latestOnTapStation(nearStation)
                                }
                                else -> {
                                    navController.triggerHandReach()
                                    latestOnTapGround(hit.first, hit.second)
                                }
                            }
                        }
                    }
                }
            }
        }
        navController.onSurfaceTap = { x, y -> performViewportTap(x, y) }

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
                        performViewportTap(event.x, event.y)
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
                    moodStat = latestMoodStat,
                    energyStat = latestEnergyStat,
                    headLookEnabled = latestHeadLook,
                    customAnim = latestCustomAnim,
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
                    val sceneReadyNow = holder.palAsset != null && (!latestExpectsEnv || holder.envAsset != null)
                    if (sceneReadyNow) {
                        holder.warmedFramesAfterPal++
                        if (!isFirstSceneReady && holder.warmedFramesAfterPal >= 6) {
                            isFirstSceneReady = true
                        }
                    }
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
            navController.onSurfaceTap = null
            onFrameSampleProviderReady(null)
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

    // Apply day/night lighting & Studio rim highlight changes
    LaunchedEffect(worldState.value, lightingProfile, studioRimLight) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        holder.lightRig.applyProfile(lightingProfile)
        holder.lightRig.setStudioRimEnabled(studioRimLight)
        updateSkyClearOptions(holder.renderer, lightingProfile)
    }

    // Swap environment diorama .glb whenever environment changes (read off Main Thread)
    LaunchedEffect(worldState.value, environment?.id, environment?.glbAssetPath) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val envPath = environment?.glbAssetPath
        val envKey = envPath ?: "__none__"
        if (holder.loadedEnvKey == envKey) return@LaunchedEffect
        if (envPath == null) {
            holder.unloadEnvironment()
            holder.loadedEnvKey = envKey
        } else {
            runCatchingCancellable {
                val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes(envPath) }
                if (!holder.isDestroyed) {
                    holder.loadEnvironment(envKey, buf)
                }
            }
        }
    }

    // Load permanent interactive island stations & pickup items asynchronously after Pal & Env are visible
    LaunchedEffect(worldState.value) {
        val holder = worldState.value ?: return@LaunchedEffect
        while (!holder.isDestroyed && (holder.palAsset == null || holder.warmedFramesAfterPal < 6)) {
            delay(32L)
        }
        if (holder.isDestroyed) return@LaunchedEffect

        val stationsById = WorldNavigationController.WORLD_STATIONS.associateBy { it.id }
        val permanentStations = listOfNotNull(
            stationsById["station_tidepool"]?.let { it to assetCatalog.resolvePropAssetPath("placeholders/prop_water_pool_placeholder.glb") },
            stationsById["station_nap"]?.let { it to assetCatalog.resolvePropAssetPath("props/japanese_cushion.glb") },
            stationsById["station_bed"]?.let { it to assetCatalog.resolvePropAssetPath("props/pal_bed_primitive.glb") },
        )
        for ((station, assetPath) in permanentStations) {
            if (holder.isDestroyed) return@LaunchedEffect
            runCatchingCancellable {
                val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes(assetPath) }
                if (!holder.isDestroyed) holder.loadWorldStationProp(station, buf)
            }
            delay(80L)
        }
        // Load lighter pickup items first, deferring heavy optional 16MB props (e.g. cake_set) last
        val orderedItems = listOf(
            WorldItemKind.BERRY,
            WorldItemKind.SPONGE,
            WorldItemKind.SPHERE,
            WorldItemKind.BREAD,
        )
        for (item in orderedItems) {
            if (holder.isDestroyed) return@LaunchedEffect
            val resolved = assetCatalog.resolvePropAssetPath(item.assetPath)
            runCatchingCancellable {
                val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes(resolved) }
                if (!holder.isDestroyed) holder.loadWorldItemAsset(item, buf)
            }
            delay(95L)
        }
    }

    // Toggle reference floor grid mesh in World
    LaunchedEffect(worldState.value, playbackConfig.showGrid) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        if (playbackConfig.showGrid) {
            runCatchingCancellable {
                val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes("placeholders/prop_grid_reference.glb") }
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
                runCatchingCancellable {
                    val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes("placeholders/avatar_companion_placeholder.glb") }
                    if (!holder.isDestroyed) holder.loadThirdPersonAvatar(buf)
                }
            }
            CameraNavMode.FIRST_PERSON -> {
                runCatchingCancellable {
                    val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes("placeholders/avatar_fp_hands_placeholder.glb") }
                    if (!holder.isDestroyed) holder.loadFirstPersonHands(buf)
                }
            }
        }
    }

    // Swap Pal .glb whenever selected Pal changes (deduplicated & read off Main Thread)
    LaunchedEffect(worldState.value, pal?.id, pal?.localFilePath, pal?.assetPath) {
        val holder = worldState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val targetPal = pal ?: return@LaunchedEffect
        val palKey = "${targetPal.id}|${targetPal.localFilePath}|${targetPal.assetPath}"
        if (holder.loadedPalKey == palKey && holder.palAsset != null) {
            return@LaunchedEffect
        }
        val t0 = System.currentTimeMillis()
        runCatchingCancellable {
            val (buf, eyeBmp) = withContext(Dispatchers.IO) {
                val pkgJob = async(Dispatchers.Default) {
                    FilamentShaderLibrary.prewarmEyeAndBrowPackages()
                }
                val bytesBuf = assetCatalog.readPalGlbBytes(targetPal)
                val eyePath = assetCatalog.resolveEyeAtlasPath(targetPal.id)
                val decodedEye = if (eyePath != null) {
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inPremultiplied = false }
                        context.assets.open(eyePath).use { BitmapFactory.decodeStream(it, null, opts) }
                    }.getOrNull()
                } else {
                    null
                }
                pkgJob.await()
                bytesBuf to decodedEye
            }
            if (holder.isDestroyed) {
                eyeBmp?.recycle()
                return@LaunchedEffect
            }

            val asset = holder.loadPal(
                palKey = palKey,
                buffer = buf,
                isRealModel = !targetPal.isPlaceholder,
                eyeBitmap = eyeBmp,
                shaderMode = shaderMode,
                sunDirection = lightingProfile.sunDirection,
                accentColorRgb = hexToRgbArray(targetPal.accentHex),
            )
            eyeBmp?.recycle()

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
                "PetWorld loaded pal=${targetPal.id} clips=${names.size} joints=${diag.jointCount} ms=${diag.loadDurationMs}",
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
            runCatchingCancellable {
                val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes(resolvedPath) }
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

    Box(modifier = modifier) {
        val view = worldState.value?.surfaceView
        if (view != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { view },
            )
        }
        // Seamless sky backdrop until Filament completes initial GL uploads & 2 warmed frames
        AnimatedVisibility(
            visible = !isFirstSceneReady,
            exit = fadeOut(animationSpec = tween(durationMillis = 180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(lightingProfile.skyTopColorHex),
                                Color(lightingProfile.skyBottomColorHex),
                            )
                        )
                    )
            )
        }
    }
}

private fun updateSkyClearOptions(renderer: Renderer, profile: SceneLightingProfile) {
    fun linearize(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    val botR = linearize(((profile.skyBottomColorHex shr 16) and 0xFF) / 255.0)
    val botG = linearize(((profile.skyBottomColorHex shr 8) and 0xFF) / 255.0)
    val botB = linearize((profile.skyBottomColorHex and 0xFF) / 255.0)
    val opts = renderer.clearOptions
    opts.clear = true
    opts.discard = true
    opts.clearColor = doubleArrayOf(botR, botG, botB, 1.0)
    renderer.clearOptions = opts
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
    var envAsset: FilamentAsset? = null
        private set
    var loadedPalKey: String? = null
        private set
    var loadedEnvKey: String? = null
    var warmedFramesAfterPal: Int = 0
    private var propAsset: FilamentAsset? = null
    private var gridAsset: FilamentAsset? = null
    private var companionAvatarAsset: FilamentAsset? = null
    private var fpHandsAsset: FilamentAsset? = null
    private var propAssetLabel: String = ""
    private var isRealPalModel: Boolean = false

    private var palMetrics: FilamentLightingHelper.CachedGroundMetrics? = null
    private var propMetrics: FilamentLightingHelper.CachedGroundMetrics? = null
    private var avatarMetrics: FilamentLightingHelper.CachedGroundMetrics? = null
    private val worldItemMetrics = EnumMap<WorldItemKind, FilamentLightingHelper.CachedGroundMetrics>(WorldItemKind::class.java)
    private val hiddenWorldItems = EnumSet.noneOf(WorldItemKind::class.java)

    // Preallocated scratch matrices to keep Choreographer 60/120Hz loop allocation-free
    private val palMatrixBuf = FloatArray(16)
    private val propMatrixBuf = FloatArray(16)
    private val itemMatrixBuf = FloatArray(16)
    private val avatarMatrixBuf = FloatArray(16)
    private val fpHandsMatrixBuf = FloatArray(16)
    private val staticStationBuf = FloatArray(16)

    private var palEntitySet = emptySet<Int>()
    private val stationPropAssets = mutableMapOf<String, Pair<WorldStation, FilamentAsset>>()
    private val stationEntityMap = mutableMapOf<Int, WorldStation>()
    private val worldItemAssets = mutableMapOf<WorldItemKind, FilamentAsset>()
    private val worldItemEntityMap = mutableMapOf<Int, WorldItemKind>()
    private var propClockSec = 0f
    private var currentClipIndex = 0
    private var currentClipTimeSec = 0f
    private var currentClipLoop = true
    private var previousClipIndex = -1
    private var previousClipTimeSec = 0f
    private var previousClipLoop = true
    private var crossFadeElapsedSec = 0f
    private var activeCrossFadeDurationSec = 0.28f
    private var awaitingInitialClipSync = false
    private var worldClockSec = 0f
    private var recordClockSec = 0f
    private var smoothPalWorldY = 0f
    private var smoothHeadYawDeg = 0f
    private var smoothHeadPitchDeg = 0f
    private var lastHadMorphWeights = false
    private var finishedNotifiedForCurrentPlay = false

    // Lightweight scalar snapshot state for on-demand photo captures (avoids per-frame heap allocs)
    private var snapPalX = 0f
    private var snapPalY = 0f
    private var snapPalZ = 0f
    private var snapPalYaw = 0f
    private var snapCrossFadeAlpha = 1f
    private var snapEyeU = 0f
    private var snapEyeV = 0f
    private var snapHideBrows = false
    private var snapPropX = 0f
    private var snapPropY = 0f
    private var snapPropZ = 0f
    private var snapPropYaw = 0f
    private var snapCamEye = FloatArray(3)
    private var snapCamCenter = FloatArray(3)
    private var snapCamUp = floatArrayOf(0f, 1f, 0f)
    private var snapHeldItemPath: String? = null
    private var snapHasHeldItemMat = false
    private var snapHeldItemMat = FloatArray(16)
    private var snapHasBuddyMat = false
    private var snapBuddyMat = FloatArray(16)
    private var snapHasFpHandsMat = false
    private var snapFpHandsMat = FloatArray(16)

    fun markDestroyed() {
        isDestroyed = true
    }

    fun isPalEntity(entity: Int): Boolean = entity != 0 && entity in palEntitySet

    fun findPickedWorldItem(entity: Int): WorldItemKind? = if (entity != 0) worldItemEntityMap[entity] else null

    fun findPickedStation(entity: Int): WorldStation? = if (entity != 0) stationEntityMap[entity] else null

    fun captureLatestSnapshotSample(
        cfg: PlaybackConfig,
        activePropPath: String?,
    ): RecordedFrameSample? {
        if (isDestroyed || palAsset == null) return null
        val bones = linkedMapOf<String, FloatArray>()
        if (abs(smoothHeadYawDeg) > 0.1f || abs(smoothHeadPitchDeg) > 0.1f) {
            bones["neck"] = floatArrayOf(smoothHeadPitchDeg * 0.42f, smoothHeadYawDeg * 0.42f, 0f)
            bones["head"] = floatArrayOf(smoothHeadPitchDeg * 0.58f, smoothHeadYawDeg * 0.58f, 0f)
        }
        return RecordedFrameSample(
            timeSec = 0f,
            palX = snapPalX,
            palY = snapPalY,
            palZ = snapPalZ,
            palYawDeg = snapPalYaw,
            clipIndex = currentClipIndex,
            clipTimeSec = currentClipTimeSec,
            prevClipIndex = previousClipIndex,
            prevClipTimeSec = previousClipTimeSec,
            crossFadeAlpha = snapCrossFadeAlpha,
            eyeUOffset = snapEyeU,
            eyeVOffset = snapEyeV,
            propAssetPath = activePropPath,
            propX = snapPropX,
            propY = snapPropY,
            propZ = snapPropZ,
            propYawDeg = snapPropYaw,
            propClipTimeSec = propClockSec,
            cameraEye = snapCamEye.copyOf(),
            cameraCenter = snapCamCenter.copyOf(),
            cameraUp = snapCamUp.copyOf(),
            hideBrows = snapHideBrows,
            palScaleMultiplier = cfg.modelScaleMultiplier,
            morphWeights = cfg.morphWeights.toList(),
            fpHandsMatrix = if (snapHasFpHandsMat) snapFpHandsMat.copyOf() else null,
            buddyAvatarMatrix = if (snapHasBuddyMat) snapBuddyMat.copyOf() else null,
            heldItemAssetPath = snapHeldItemPath,
            heldItemMatrix = if (snapHasHeldItemMat) snapHeldItemMat.copyOf() else null,
            cameraFovDeg = 46.0,
            boneRotationsDeg = bones,
        )
    }

    fun loadWorldStationProp(station: WorldStation, buffer: java.nio.Buffer) {
        stationPropAssets.remove(station.id)?.let { (_, old) ->
            old.renderableEntities.forEach { stationEntityMap.remove(it) }
            scene.removeEntities(old.entities)
            assetLoader.destroyAsset(old)
        }
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        // Compute static landmark transform ONCE instead of every frame
        val rootInst = engine.transformManager.getInstance(asset.root)
        if (rootInst != 0) {
            val (extent, yaw) = when (station.id) {
                "station_bed" -> 1.45f to 22f
                "station_nap" -> 1.00f to -16f
                "station_tidepool" -> 2.35f to 0f
                else -> 1.0f to 0f
            }
            FilamentLightingHelper.writeNormalizedGroundTransform(
                metrics = FilamentLightingHelper.extractGroundMetrics(asset),
                targetExtentMeters = extent,
                worldOffsetX = station.worldX,
                worldOffsetY = 0f,
                worldOffsetZ = station.worldZ,
                yawDegrees = yaw,
                outMatrix = staticStationBuf,
            )
            engine.transformManager.setTransform(rootInst, staticStationBuf)
        }
        scene.addEntities(asset.entities)
        stationPropAssets[station.id] = station to asset
        asset.renderableEntities.forEach { stationEntityMap[it] = station }
    }

    fun loadWorldItemAsset(kind: WorldItemKind, buffer: java.nio.Buffer) {
        worldItemAssets.remove(kind)?.let { old ->
            old.renderableEntities.forEach { worldItemEntityMap.remove(it) }
            scene.removeEntities(old.entities)
            assetLoader.destroyAsset(old)
        }
        hiddenWorldItems.remove(kind)
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        val metrics = FilamentLightingHelper.extractGroundMetrics(asset)
        worldItemMetrics[kind] = metrics
        val rootInst = engine.transformManager.getInstance(asset.root)
        if (rootInst != 0) {
            FilamentLightingHelper.writeNormalizedGroundTransform(
                metrics = metrics,
                targetExtentMeters = kind.targetExtentM,
                worldOffsetX = kind.homeX,
                worldOffsetY = 0.05f,
                worldOffsetZ = kind.homeZ,
                yawDegrees = (kind.ordinal * 45f) % 360f,
                outMatrix = itemMatrixBuf,
            )
            engine.transformManager.setTransform(rootInst, itemMatrixBuf)
        }
        scene.addEntities(asset.entities)
        worldItemAssets[kind] = asset
        asset.renderableEntities.forEach { worldItemEntityMap[it] = kind }
    }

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
        avatarMetrics = FilamentLightingHelper.extractGroundMetrics(asset)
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
            avatarMetrics = null
        }
        fpHandsAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            fpHandsAsset = null
        }
    }

    fun loadEnvironment(envKey: String, buffer: java.nio.Buffer) {
        unloadEnvironment()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        // Position environment stage so the center grass/sand surface sits right at y = 0.0
        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            Matrix.setIdentityM(staticStationBuf, 0)
            tm.setTransform(rootInst, staticStationBuf)
        }
        scene.addEntities(asset.entities)
        envAsset = asset
        loadedEnvKey = envKey
    }

    fun unloadEnvironment() {
        envAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            envAsset = null
            loadedEnvKey = null
        }
    }

    fun loadPal(
        palKey: String,
        buffer: java.nio.Buffer,
        isRealModel: Boolean,
        eyeBitmap: android.graphics.Bitmap?,
        shaderMode: ShaderVisualMode,
        sunDirection: FloatArray,
        accentColorRgb: FloatArray,
    ): FilamentAsset {
        val hadPrev = palAsset != null
        unloadPal()
        if (hadPrev) {
            engine.flushAndWait()
        }
        val asset = assetLoader.createAsset(buffer)
            ?: throw IllegalStateException("gltfio could not parse Pal .glb")
        resourceLoader.loadResources(asset)
        // Flush GL queue so 2048x2048 textures upload completely before freeing CPU source data or rendering frame 0
        engine.flushAndWait()
        asset.releaseSourceData()

        val metrics = FilamentLightingHelper.extractGroundMetrics(asset)
        palMetrics = metrics
        isRealPalModel = isRealModel
        smoothPalWorldY = if (isRealModel) 0.22f else 0f

        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            FilamentLightingHelper.writeNormalizedGroundTransform(
                metrics = metrics,
                targetExtentMeters = 1.08f,
                worldOffsetY = smoothPalWorldY,
                preferVerticalSpan = true,
                outMatrix = palMatrixBuf,
            )
            tm.setTransform(rootInst, palMatrixBuf)
        }

        val anim = asset.instance.animator
        val idleIdx = (0 until anim.animationCount).firstOrNull {
            anim.getAnimationName(it).contains("idle", ignoreCase = true)
        } ?: 0
        currentClipIndex = idleIdx
        currentClipTimeSec = 0f
        currentClipLoop = true
        previousClipIndex = -1
        previousClipTimeSec = 0f
        previousClipLoop = true
        crossFadeElapsedSec = 0f
        finishedNotifiedForCurrentPlay = false
        awaitingInitialClipSync = true

        if (anim.animationCount > 0) {
            anim.applyAnimation(idleIdx, 0f)
            anim.updateBoneMatrices()
        }

        // Install PBR eye & UV1-masked brow shaders BEFORE adding entities to the live scene
        shaderLib.captureOriginalMaterials(asset)
        shaderLib.installEyeAtlasMaterial(asset, eyeBitmap)
        shaderLib.updateEyeAtlasOffset(0f, 0f)
        shaderLib.updateBrowVisibility(true)
        if (shaderMode != ShaderVisualMode.PBR_NATIVE) {
            shaderLib.applyShaderMode(
                asset = asset,
                mode = shaderMode,
                sunDirection = sunDirection,
                accentColorRgb = accentColorRgb,
            )
        }

        scene.addEntities(asset.entities)
        palAsset = asset
        loadedPalKey = palKey
        palEntitySet = asset.renderableEntities.toSet()
        warmedFramesAfterPal = 0
        return asset
    }

    fun unloadPal() {
        smoothHeadYawDeg = 0f
        smoothHeadPitchDeg = 0f
        lastHadMorphWeights = false
        shaderLib.restoreOriginalMaterials(palAsset)
        palAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
            palAsset = null
            loadedPalKey = null
            palMetrics = null
            palEntitySet = emptySet()
        }
    }

    fun loadProp(buffer: java.nio.Buffer, label: String = "") {
        unloadProp()
        val asset = assetLoader.createAsset(buffer) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        propMetrics = FilamentLightingHelper.extractGroundMetrics(asset)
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
            propMetrics = null
            propAssetLabel = ""
        }
    }

    fun clearAllAssets() {
        unloadAvatars()
        unloadGrid()
        unloadProp()
        stationPropAssets.values.forEach { (_, asset) ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
        }
        stationPropAssets.clear()
        stationEntityMap.clear()
        worldItemAssets.values.forEach { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
        }
        worldItemAssets.clear()
        worldItemMetrics.clear()
        hiddenWorldItems.clear()
        worldItemEntityMap.clear()
        unloadPal()
        unloadEnvironment()
    }

    fun tickFrame(
        cfg: PlaybackConfig,
        actionState: PetActionState,
        navController: WorldNavigationController,
        navMode: CameraNavMode,
        activePropPath: String?,
        moodStat: Float,
        energyStat: Float,
        headLookEnabled: Boolean,
        customAnim: PoseAndGlbParser.ParsedGlbAnimation?,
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
        val palYaw = navController.palYawDeg
        var crossFadeAlpha = 1.0f
        var eyeU = 0f
        var eyeV = 0f
        var hideBrowsSample = false

        // Update Pal world position & skeletal animation
        val poolStation = WorldNavigationController.WORLD_STATIONS.firstOrNull { it.id == "station_tidepool" }
        val inWaterPool = poolStation != null &&
            kotlin.math.hypot(palWorldX - poolStation.worldX, palWorldZ - poolStation.worldZ) < 1.35f &&
            actionState == PetActionState.SPLASH

        palAsset?.let { asset ->
            val targetPalY = when {
                navController.isCarryingPal && navMode == CameraNavMode.FIRST_PERSON -> {
                    val eyeBobNow = if (kotlin.math.hypot(navController.moveInputX, navController.moveInputY) > 0.05f) {
                        sin(navController.walkBobClockSec) * 0.025f
                    } else 0f
                    val baseDown = if (isRealPalModel) 0.92f else 0.56f
                    val forwardDist = if (isRealPalModel) 3.15f else 2.05f
                    val targetY = 1.12f + eyeBobNow +
                        sin(navController.lookPitchRad) * forwardDist -
                        cos(navController.lookPitchRad) * baseDown +
                        sin(worldClockSec * 7.5f) * 0.022f
                    targetY.coerceIn(if (isRealPalModel) -0.80f else 0.08f, 1.45f)
                }
                navController.isCarryingPal && navMode == CameraNavMode.THIRD_PERSON -> {
                    (if (isRealPalModel) 0.12f else 0.58f) + sin(worldClockSec * 7.5f) * 0.03f
                }
                navController.isCarryingPal -> (if (isRealPalModel) 0.05f else 0.42f) + sin(worldClockSec * 7.5f) * 0.03f
                !isRealPalModel -> when {
                    inWaterPool -> 0.05f
                    propAsset != null && (isCushion || isBed) -> 0.16f
                    else -> 0f
                }
                inWaterPool -> 0.08f
                propAsset != null && isBed -> 0.36f
                propAsset != null && isCushion -> 0.28f
                actionState == PetActionState.SLEEP -> 0.24f
                else -> 0.22f
            }
            if (navController.isCarryingPal || abs(targetPalY - smoothPalWorldY) < 0.002f) {
                smoothPalWorldY = targetPalY
            } else {
                smoothPalWorldY += (targetPalY - smoothPalWorldY) * (dtSec * 10f).coerceIn(0f, 1f)
            }
            palWorldY = smoothPalWorldY

            val rootInst = tm.getInstance(asset.root)
            val cachedPalMetrics = palMetrics
            if (rootInst != 0 && cachedPalMetrics != null) {
                FilamentLightingHelper.writeNormalizedGroundTransform(
                    metrics = cachedPalMetrics,
                    targetExtentMeters = 1.08f * cfg.modelScaleMultiplier,
                    worldOffsetX = palWorldX,
                    worldOffsetY = palWorldY,
                    worldOffsetZ = palWorldZ,
                    yawDegrees = palYaw,
                    preferVerticalSpan = true,
                    outMatrix = palMatrixBuf,
                )
                tm.setTransform(rootInst, palMatrixBuf)
            }

            val animator = asset.instance.animator
            val count = animator.animationCount
            if (count > 0) {
                val rawIndex = cfg.selectedClipIndex.coerceIn(0, count - 1)
                if (awaitingInitialClipSync) {
                    if (rawIndex == currentClipIndex || actionState != PetActionState.IDLE) {
                        awaitingInitialClipSync = false
                    }
                }
                val safeIndex = if (awaitingInitialClipSync) currentClipIndex else rawIndex
                if (safeIndex != currentClipIndex) {
                    val prevCompleted = finishedNotifiedForCurrentPlay
                    val prevWasLoop = currentClipLoop
                    previousClipIndex = currentClipIndex
                    previousClipTimeSec = currentClipTimeSec
                    previousClipLoop = prevWasLoop
                    currentClipIndex = safeIndex
                    currentClipTimeSec = 0f
                    currentClipLoop = cfg.loopEnabled
                    crossFadeElapsedSec = 0f
                    finishedNotifiedForCurrentPlay = false
                    // Use fast crisp fade for chained/completed non-loop clips so Start->Loop never smears;
                    // smoother fade for arbitrary Idle<->Walk<->Action state changes.
                    activeCrossFadeDurationSec = if (prevCompleted || !prevWasLoop) {
                        0.10f
                    } else {
                        maxOf(cfg.crossFadeDurationSec, 0.28f)
                    }
                } else {
                    currentClipLoop = cfg.loopEnabled
                }

                val duration = animator.getAnimationDuration(currentClipIndex).coerceAtLeast(0.05f)
                val clipSpeed = if (actionState == PetActionState.WALK) cfg.playbackSpeed * 0.88f else cfg.playbackSpeed
                val scrub = cfg.manualNormalizedTime
                if (scrub != null) {
                    currentClipTimeSec = scrub * duration
                    finishedNotifiedForCurrentPlay = false
                } else if (cfg.isPlaying) {
                    currentClipTimeSec += dtSec * clipSpeed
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

                if (previousClipIndex in 0 until count && activeCrossFadeDurationSec > 0.01f) {
                    crossFadeElapsedSec += dtSec
                    if (crossFadeElapsedSec < activeCrossFadeDurationSec) {
                        val prevDur = animator.getAnimationDuration(previousClipIndex).coerceAtLeast(0.05f)
                        // Clamp non-looping outgoing clips to their end pose so Start/End never wrap back to frame 0!
                        previousClipTimeSec = if (previousClipLoop) {
                            (previousClipTimeSec + dtSec * clipSpeed) % prevDur
                        } else {
                            (previousClipTimeSec + dtSec * clipSpeed).coerceAtMost(prevDur)
                        }
                        crossFadeAlpha = (crossFadeElapsedSec / activeCrossFadeDurationSec).coerceIn(0f, 1f)
                        animator.applyCrossFade(previousClipIndex, previousClipTimeSec, crossFadeAlpha)
                    } else {
                        previousClipIndex = -1
                    }
                }
            }

            // Compute subtle smooth head look-at ONLY when standing calmly in Idle & settled out of crossfade
            var targetHeadYaw = 0f
            var targetHeadPitch = 0f
            val canLookAt = headLookEnabled &&
                actionState == PetActionState.IDLE &&
                !navController.palWalkingToTarget &&
                previousClipIndex == -1
            if (canLookAt) {
                val lookTargetX: Float
                val lookTargetY: Float
                val lookTargetZ: Float
                val maxLookDist: Float
                if (navMode != CameraNavMode.ORBIT) {
                    lookTargetX = navController.playerX
                    lookTargetY = if (navController.heldWorldItem != null) 0.96f else 1.08f
                    lookTargetZ = navController.playerZ
                    maxLookDist = 5.2f
                } else {
                    lookTargetX = cameraEye[0].toFloat()
                    lookTargetY = cameraEye[1].toFloat()
                    lookTargetZ = cameraEye[2].toFloat()
                    maxLookDist = 6.8f
                }
                val dxLook = lookTargetX - palWorldX
                val dzLook = lookTargetZ - palWorldZ
                val horizDist = hypot(dxLook, dzLook)
                if (horizDist in 0.45f..maxLookDist) {
                    val worldTargetYawDeg = Math.toDegrees(atan2(dxLook.toDouble(), dzLook.toDouble())).toFloat()
                    val relYaw = ((worldTargetYawDeg - palYaw + 540f) % 360f) - 180f
                    if (abs(relYaw) <= 45f) {
                        targetHeadYaw = (relYaw * 0.65f).coerceIn(-18f, 18f)
                        val dyLook = lookTargetY - (palWorldY + 0.72f)
                        val rawPitch = Math.toDegrees(atan2(dyLook.toDouble(), horizDist.toDouble())).toFloat()
                        targetHeadPitch = (-rawPitch * 0.65f).coerceIn(-10f, 10f)
                    }
                }
            }
            val headLerpRate = if (canLookAt) 3.0f else 7.0f
            val headLerp = (dtSec * headLerpRate).coerceIn(0.02f, 1f)
            smoothHeadYawDeg += (targetHeadYaw - smoothHeadYawDeg) * headLerp
            smoothHeadPitchDeg += (targetHeadPitch - smoothHeadPitchDeg) * headLerp

            // Keep Pet World strictly free of Studio pose/tentacle overrides; apply only gentle Idle head look-at.
            if (abs(smoothHeadYawDeg) >= 0.05f || abs(smoothHeadPitchDeg) >= 0.05f) {
                PoseAndGlbParser.applyBoneOverrides(
                    engine = engine,
                    asset = asset,
                    boneOverrides = emptyMap(),
                    headLookYawDeg = smoothHeadYawDeg,
                    headLookPitchDeg = smoothHeadPitchDeg,
                )
            }
            if (count > 0 || asset.instance.skinCount > 0) {
                animator.updateBoneMatrices()
            }

            val effectiveExpr = FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = actionState,
                overrideExpression = cfg.eyeExpression,
                autoBlinkEnabled = cfg.autoBlinkEnabled,
                clockSec = worldClockSec,
                moodStat = moodStat,
                energyStat = energyStat,
            )
            val showBrows = FilamentLightingHelper.shouldShowBrows(effectiveExpr)
            hideBrowsSample = !showBrows
            eyeU = effectiveExpr.uOffset
            eyeV = effectiveExpr.vOffset
            shaderLib.updateEyeAtlasOffset(eyeU, eyeV)
            shaderLib.updateBrowVisibility(showBrows)
            val hasMorphsNow = cfg.morphWeights.isNotEmpty()
            if (hasMorphsNow || lastHadMorphWeights) {
                FilamentLightingHelper.applyMorphWeights(engine, asset, cfg.morphWeights)
                lastHadMorphWeights = hasMorphsNow
            }
        }

        // Update 3D care prop aligned cleanly relative to Gloopie's facing direction
        var outPropX = palWorldX
        var outPropY = 0f
        var outPropZ = palWorldZ
        var outPropYaw = 0f
        val palRad = Math.toRadians(palYaw.toDouble())
        val palFwdX = sin(palRad).toFloat()
        val palFwdZ = cos(palRad).toFloat()
        val nearPermanentBedOrCushion = stationPropAssets.values.any { (st, _) ->
            ((st.id == "station_bed" && isBed) || (st.id == "station_nap" && isCushion)) &&
                kotlin.math.hypot(palWorldX - st.worldX, palWorldZ - st.worldZ) < 0.85f
        }
        propAsset?.let { prop ->
            val propAnim = prop.instance.animator
            if (propAnim.animationCount > 0) {
                propClockSec += dtSec
                val propDur = propAnim.getAnimationDuration(0).coerceAtLeast(0.1f)
                propAnim.applyAnimation(0, propClockSec % propDur)
                propAnim.updateBoneMatrices()
            }
            val rootInst = tm.getInstance(prop.root)
            val cachedPropMetrics = propMetrics
            if (rootInst != 0 && cachedPropMetrics != null) {
                val grounded = isCushion || isBed
                val isFood = isCake || propAssetLabel.contains("berry", ignoreCase = true)
                val bob = when {
                    grounded -> 0f
                    isFood -> abs(sin(worldClockSec * 3.8f)) * 0.04f
                    else -> abs(sin(worldClockSec * 4.2f)) * 0.12f
                }
                outPropYaw = when {
                    grounded -> 18f
                    isFood -> (palYaw + 180f) % 360f
                    isSphere -> 0f
                    else -> (worldClockSec * 70f) % 360f
                }
                outPropX = palWorldX + when {
                    grounded -> 0f
                    isFood -> palFwdX * 0.44f
                    isSphere -> palFwdX * 0.64f
                    isSponge -> palFwdX * 0.50f
                    else -> palFwdX * 0.46f
                }
                outPropY = when {
                    nearPermanentBedOrCushion -> -20f
                    grounded -> 0.0f
                    isFood -> 0.03f + bob
                    else -> bob
                }
                outPropZ = palWorldZ + when {
                    grounded -> 0.04f
                    isFood -> palFwdZ * 0.44f
                    isSphere -> palFwdZ * 0.64f
                    isSponge -> palFwdZ * 0.50f
                    else -> palFwdZ * 0.46f
                }
                FilamentLightingHelper.writeNormalizedGroundTransform(
                    metrics = cachedPropMetrics,
                    targetExtentMeters = when {
                        isBed -> 1.35f
                        isCushion -> 0.96f
                        isCake -> 0.38f
                        isSphere -> 0.25f
                        else -> 0.28f
                    },
                    worldOffsetX = outPropX,
                    worldOffsetY = outPropY,
                    worldOffsetZ = outPropZ,
                    yawDegrees = outPropYaw,
                    outMatrix = propMatrixBuf,
                )
                tm.setTransform(rootInst, propMatrixBuf)
            }
        }

        // Update permanent pickupable world items (grounded or held in player's hand)
        val nowMs = System.currentTimeMillis()
        val walkMovingForBob = kotlin.math.hypot(navController.moveInputX, navController.moveInputY) > 0.05f
        val eyeBobForHold = if (walkMovingForBob) sin(navController.walkBobClockSec) * 0.025f else 0f
        val playerYawDeg = Math.toDegrees(navController.playerYawRad.toDouble()).toFloat()
        val playerPitchDeg = Math.toDegrees(navController.lookPitchRad.toDouble()).toFloat()

        snapHeldItemPath = null
        snapHasHeldItemMat = false
        snapHasBuddyMat = false
        snapHasFpHandsMat = false

        worldItemAssets.forEach { (kind, itemAsset) ->
            val rootInst = tm.getInstance(itemAsset.root)
            val metrics = worldItemMetrics[kind]
            if (rootInst != 0 && metrics != null) {
                if (navController.heldWorldItem == kind) {
                    hiddenWorldItems.remove(kind)
                    when (navMode) {
                        CameraNavMode.FIRST_PERSON -> computeHeldCameraMatrix(
                            metrics = metrics,
                            targetExtentMeters = kind.targetExtentM * 0.72f,
                            eyeX = navController.playerX,
                            eyeY = 1.12f + eyeBobForHold,
                            eyeZ = navController.playerZ,
                            yawDeg = playerYawDeg,
                            pitchDeg = playerPitchDeg,
                            localX = 0.16f,
                            localY = -0.14f + sin(worldClockSec * 2.8f) * 0.01f,
                            localZ = -0.44f,
                            spinDeg = (worldClockSec * 55f) % 360f,
                            outMatrix = itemMatrixBuf,
                        )
                        CameraNavMode.THIRD_PERSON -> FilamentLightingHelper.writeNormalizedGroundTransform(
                            metrics = metrics,
                            targetExtentMeters = kind.targetExtentM * 0.85f,
                            worldOffsetX = navController.playerX - cos(navController.playerYawRad) * 0.24f + sin(navController.playerYawRad) * 0.24f,
                            worldOffsetY = 0.56f,
                            worldOffsetZ = navController.playerZ + sin(navController.playerYawRad) * 0.24f + cos(navController.playerYawRad) * 0.24f,
                            yawDegrees = (worldClockSec * 65f) % 360f,
                            outMatrix = itemMatrixBuf,
                        )
                        CameraNavMode.ORBIT -> FilamentLightingHelper.writeNormalizedGroundTransform(
                            metrics = metrics,
                            targetExtentMeters = kind.targetExtentM,
                            worldOffsetX = palWorldX + 0.72f,
                            worldOffsetY = 0.72f + abs(sin(worldClockSec * 3.0f)) * 0.08f,
                            worldOffsetZ = palWorldZ + 0.56f,
                            yawDegrees = (worldClockSec * 80f) % 360f,
                            outMatrix = itemMatrixBuf,
                        )
                    }
                    tm.setTransform(rootInst, itemMatrixBuf)
                    snapHeldItemPath = kind.assetPath
                    System.arraycopy(itemMatrixBuf, 0, snapHeldItemMat, 0, 16)
                    snapHasHeldItemMat = true
                } else if (navController.isWorldItemAvailableOnGround(kind, nowMs)) {
                    hiddenWorldItems.remove(kind)
                    val itemHover = 0.05f + abs(sin(worldClockSec * 2.2f + kind.ordinal)) * 0.03f
                    FilamentLightingHelper.writeNormalizedGroundTransform(
                        metrics = metrics,
                        targetExtentMeters = kind.targetExtentM,
                        worldOffsetX = kind.homeX,
                        worldOffsetY = itemHover,
                        worldOffsetZ = kind.homeZ,
                        yawDegrees = (worldClockSec * 32f + kind.ordinal * 45f) % 360f,
                        outMatrix = itemMatrixBuf,
                    )
                    tm.setTransform(rootInst, itemMatrixBuf)
                } else if (hiddenWorldItems.add(kind)) {
                    FilamentLightingHelper.writeNormalizedGroundTransform(
                        metrics = metrics,
                        targetExtentMeters = kind.targetExtentM,
                        worldOffsetX = kind.homeX,
                        worldOffsetY = -20f,
                        worldOffsetZ = kind.homeZ,
                        outMatrix = itemMatrixBuf,
                    )
                    tm.setTransform(rootInst, itemMatrixBuf)
                }
            }
        }

        // Update 3P Gray Companion Avatar or 1P Foreground Gray Hands
        companionAvatarAsset?.let { av ->
            val avMetrics = avatarMetrics
            if (navMode == CameraNavMode.THIRD_PERSON && avMetrics != null) {
                val rootInst = tm.getInstance(av.root)
                if (rootInst != 0) {
                    val walkBob = if (kotlin.math.hypot(navController.moveInputX, navController.moveInputY) > 0.05f) {
                        abs(sin(navController.walkBobClockSec)) * 0.06f
                    } else 0f
                    val reachShift = if (navController.handReachTimerSec > 0f) 0.14f else 0f
                    val yawDeg = Math.toDegrees(navController.playerYawRad.toDouble()).toFloat()
                    FilamentLightingHelper.writeNormalizedGroundTransform(
                        metrics = avMetrics,
                        targetExtentMeters = 1.25f,
                        worldOffsetX = navController.playerX + kotlin.math.sin(navController.playerYawRad) * reachShift,
                        worldOffsetY = walkBob,
                        worldOffsetZ = navController.playerZ + kotlin.math.cos(navController.playerYawRad) * reachShift,
                        yawDegrees = yawDeg,
                        outMatrix = avatarMatrixBuf,
                    )
                    tm.setTransform(rootInst, avatarMatrixBuf)
                    System.arraycopy(avatarMatrixBuf, 0, snapBuddyMat, 0, 16)
                    snapHasBuddyMat = true
                }
            }
        }

        fpHandsAsset?.let { hands ->
            if (navMode == CameraNavMode.FIRST_PERSON) {
                val rootInst = tm.getInstance(hands.root)
                if (rootInst != 0) {
                    val walkMoving = kotlin.math.hypot(navController.moveInputX, navController.moveInputY) > 0.05f
                    val eyeBob = if (walkMoving) sin(navController.walkBobClockSec) * 0.025f else 0f
                    val idleSwayY = if (walkMoving) 0f else sin(worldClockSec * 2.2f) * 0.006f
                    val reachFwd = if (navController.handReachTimerSec > 0f) {
                        sin((navController.handReachTimerSec / 0.55f) * Math.PI).toFloat() * 0.16f
                    } else 0f
                    val yawDeg = Math.toDegrees(navController.playerYawRad.toDouble()).toFloat()
                    val pitchDeg = Math.toDegrees(navController.lookPitchRad.toDouble()).toFloat()

                    Matrix.setIdentityM(fpHandsMatrixBuf, 0)
                    Matrix.translateM(fpHandsMatrixBuf, 0, navController.playerX, 1.12f + eyeBob, navController.playerZ)
                    Matrix.rotateM(fpHandsMatrixBuf, 0, yawDeg + 180f, 0f, 1f, 0f)
                    Matrix.rotateM(fpHandsMatrixBuf, 0, pitchDeg, 1f, 0f, 0f)
                    Matrix.translateM(fpHandsMatrixBuf, 0, 0f, -0.048f + idleSwayY, -0.28f - reachFwd)
                    Matrix.scaleM(fpHandsMatrixBuf, 0, 0.30f, 0.32f, 0.55f)
                    tm.setTransform(rootInst, fpHandsMatrixBuf)
                    System.arraycopy(fpHandsMatrixBuf, 0, snapFpHandsMat, 0, 16)
                    snapHasFpHandsMat = true
                }
            }
        }

        // Update lightweight scalar snapshot state (zero heap allocations on live frames!)
        snapPalX = palWorldX
        snapPalY = palWorldY
        snapPalZ = palWorldZ
        snapPalYaw = palYaw
        snapCrossFadeAlpha = crossFadeAlpha
        snapEyeU = eyeU
        snapEyeV = eyeV
        snapHideBrows = hideBrowsSample
        snapPropX = outPropX
        snapPropY = outPropY
        snapPropZ = outPropZ
        snapPropYaw = outPropYaw
        snapCamEye[0] = cameraEye[0].toFloat(); snapCamEye[1] = cameraEye[1].toFloat(); snapCamEye[2] = cameraEye[2].toFloat()
        snapCamCenter[0] = cameraCenter[0].toFloat(); snapCamCenter[1] = cameraCenter[1].toFloat(); snapCamCenter[2] = cameraCenter[2].toFloat()
        snapCamUp[0] = cameraUp[0].toFloat(); snapCamUp[1] = cameraUp[1].toFloat(); snapCamUp[2] = cameraUp[2].toFloat()

        if (!captureSample) return null

        val boneSnapshot = linkedMapOf<String, FloatArray>()
        if (abs(smoothHeadYawDeg) > 0.1f || abs(smoothHeadPitchDeg) > 0.1f) {
            boneSnapshot["neck"] = floatArrayOf(smoothHeadPitchDeg * 0.42f, smoothHeadYawDeg * 0.42f, 0f)
            boneSnapshot["head"] = floatArrayOf(smoothHeadPitchDeg * 0.58f, smoothHeadYawDeg * 0.58f, 0f)
        }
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
            cameraEye = snapCamEye.copyOf(),
            cameraCenter = snapCamCenter.copyOf(),
            cameraUp = snapCamUp.copyOf(),
            hideBrows = hideBrowsSample,
            palScaleMultiplier = cfg.modelScaleMultiplier,
            morphWeights = cfg.morphWeights.toList(),
            fpHandsMatrix = if (snapHasFpHandsMat) snapFpHandsMat.copyOf() else null,
            buddyAvatarMatrix = if (snapHasBuddyMat) snapBuddyMat.copyOf() else null,
            heldItemAssetPath = snapHeldItemPath,
            heldItemMatrix = if (snapHasHeldItemMat) snapHeldItemMat.copyOf() else null,
            cameraFovDeg = 46.0,
            boneRotationsDeg = boneSnapshot,
        )
    }

    private fun computeHeldCameraMatrix(
        metrics: FilamentLightingHelper.CachedGroundMetrics,
        targetExtentMeters: Float,
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        yawDeg: Float,
        pitchDeg: Float,
        localX: Float,
        localY: Float,
        localZ: Float,
        spinDeg: Float,
        outMatrix: FloatArray,
    ) {
        val s = targetExtentMeters / metrics.maxSpan
        val centerY = metrics.minY + metrics.verticalSpan * 0.5f
        Matrix.setIdentityM(outMatrix, 0)
        Matrix.translateM(outMatrix, 0, eyeX, eyeY, eyeZ)
        Matrix.rotateM(outMatrix, 0, yawDeg + 180f, 0f, 1f, 0f)
        Matrix.rotateM(outMatrix, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.translateM(outMatrix, 0, localX, localY, localZ)
        Matrix.rotateM(outMatrix, 0, spinDeg, 0f, 1f, 0f)
        Matrix.scaleM(outMatrix, 0, s, s, s)
        Matrix.translateM(outMatrix, 0, -metrics.centerX, -centerY, -metrics.centerZ)
    }
}
