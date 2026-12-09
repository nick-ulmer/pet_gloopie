package com.example.pet_gloopie.render

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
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
import com.example.pet_gloopie.animation.PoseAndGlbParser
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.PoseBoneGroup
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.ShaderVisualMode
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Float3
import com.google.android.filament.utils.Manipulator
import com.google.android.filament.utils.ModelViewer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * **Prototype 2: Direct Filament `ModelViewer` Studio Inspector**.
 *
 * Uses Google Filament's official `ModelViewer` utility (`filament-utils-android`) wired to a
 * native Android [SurfaceView] inside Compose via [AndroidView].
 *
 * Critical Filament `ModelViewer` lifecycle detail (fixed after observing detach crash):
 * - Internally, `ModelViewer`'s constructor registers an `OnAttachStateChangeListener` on the
 *   [SurfaceView] that automatically invokes `modelViewer.destroy()` (destroying `Scene`, `View`,
 *   `Renderer`, and `Engine`) as soon as Compose removes the `AndroidView` from the window —
 *   which occurs **before** `DisposableEffect.onDispose` runs!
 * - To guarantee clean, crash-free teardown in exact reverse ownership order regardless of whether
 *   the view detaches first or `onDispose` runs directly, we register our own
 *   `OnAttachStateChangeListener` **before** constructing `ModelViewer` (Android dispatches attach
 *   listeners in registration order) so our `SceneRig` and `FilamentShaderLibrary` clean up while
 *   `Scene` and `Engine` are still alive, and `onDispose` uses an idempotent `isDestroyed` guard.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun FilamentStudioViewport(
    modifier: Modifier = Modifier,
    pal: PalAssetOption?,
    playbackConfig: PlaybackConfig,
    shaderMode: ShaderVisualMode,
    lightingProfile: SceneLightingProfile,
    studioRimLight: Boolean = true,
    activeCustomAnimation: PoseAndGlbParser.ParsedGlbAnimation? = null,
    isTimelineRecording: Boolean = false,
    onSurfaceReady: (SurfaceView?) -> Unit,
    onFrameSampleProviderReady: ((() -> RecordedFrameSample?)?) -> Unit = {},
    onPoseGizmoScreenPos: (Pair<Float, Float>?) -> Unit = {},
    onSelectBoneByTap: (String) -> Unit = {},
    onDragBoneDelta: (Float, Float) -> Unit = { _, _ -> },
    onModelLoaded: (ModelDiagnostics, List<String>, List<Float>) -> Unit,
    onModelLoadError: (String, String) -> Unit,
    onTapPal: () -> Unit,
    onNonLoopClipFinished: () -> Unit = {},
    onRecordFrameSample: (RecordedFrameSample) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val assetCatalog = remember(context) { AssetCatalog(context) }

    val latestPlayback by rememberUpdatedState(playbackConfig)
    val latestCustomAnim by rememberUpdatedState(activeCustomAnimation)
    val latestIsRecording by rememberUpdatedState(isTimelineRecording)
    val latestOnPoseGizmo by rememberUpdatedState(onPoseGizmoScreenPos)
    val latestOnSelectBone by rememberUpdatedState(onSelectBoneByTap)
    val latestOnDragBone by rememberUpdatedState(onDragBoneDelta)
    val latestOnTapPal by rememberUpdatedState(onTapPal)
    val latestOnModelLoaded by rememberUpdatedState(onModelLoaded)
    val latestOnModelError by rememberUpdatedState(onModelLoadError)
    val latestOnClipFinished by rememberUpdatedState(onNonLoopClipFinished)
    val latestOnRecordSample by rememberUpdatedState(onRecordFrameSample)

    val holderState = remember { mutableStateOf<StudioViewerHolder?>(null) }

    DisposableEffect(Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        val surfaceView = SurfaceView(context)
        val choreographer = Choreographer.getInstance()

        // IMPORTANT: Register pre-detach listener BEFORE constructing ModelViewer so our cleanup
        // runs before ModelViewer's internal addDetachListener destroys the Scene and Engine!
        var holderRef: StudioViewerHolder? = null
        var frameCallbackRef: Choreographer.FrameCallback? = null
        var lifecycleObserverRef: LifecycleEventObserver? = null

        val preDetachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                val h = holderRef ?: return
                onSurfaceReady(null)
                frameCallbackRef?.let { choreographer.removeFrameCallback(it) }
                lifecycleObserverRef?.let { lifecycleOwner.lifecycle.removeObserver(it) }
                surfaceView.setOnTouchListener(null)
                // Tear down our custom scene/shader resources while ModelViewer's Engine/Scene
                // are still alive; ModelViewer's own detach listener runs next and destroys Engine.
                h.cleanupOwnedResources(destroyModelViewerToo = false)
            }
        }
        surfaceView.addOnAttachStateChangeListener(preDetachListener)

        val engine = Engine.create()
        val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
            isOpaque = true
        }
        // Frame the unit-cube model cleanly above the Studio dock with comfortable tentacle margin
        val manipulator = Manipulator.Builder()
            .targetPosition(0f, -0.32f, 0f)
            .orbitHomePosition(0.35f, 1.05f, 6.2f)
            .orbitSpeed(0.008f, 0.008f)
            .zoomSpeed(0.04f)
            .build(Manipulator.Mode.ORBIT)

        val modelViewer = ModelViewer(
            surfaceView = surfaceView,
            engine = engine,
            uiHelper = uiHelper,
            manipulator = manipulator,
        )
        FilamentLightingHelper.configureMobileView(modelViewer.view)

        // Disable ModelViewer's internal auto-advance so we drive Animator manually with full
        // crossfade blending, speed multipliers, loop toggling, and timeline scrubbing.
        modelViewer.autoPlayAnimations = false

        // Replace ModelViewer's default white light with our shared configurable lighting rig
        val lm = engine.lightManager
        val defaultLight = modelViewer.light
        if (lm.hasComponent(defaultLight)) {
            lm.setIntensity(lm.getInstance(defaultLight), 0f)
        }

        val lightRig = FilamentLightingHelper.SceneRig(engine, modelViewer.scene)
        val shaderLib = FilamentShaderLibrary(engine)
        val extraMatProvider = UbershaderProvider(engine)
        val extraLoader = AssetLoader(engine, extraMatProvider, EntityManager.get())
        val extraResources = ResourceLoader(engine)

        val holder = StudioViewerHolder(
            surfaceView = surfaceView,
            engine = engine,
            modelViewer = modelViewer,
            manipulator = manipulator,
            lightRig = lightRig,
            shaderLib = shaderLib,
            extraMatProvider = extraMatProvider,
            extraLoader = extraLoader,
            extraResources = extraResources,
        )
        holderRef = holder
        holderState.value = holder
        onSurfaceReady(surfaceView)
        onFrameSampleProviderReady {
            if (holder.isDestroyed) null else holder.captureCurrentSample(latestPlayback, latestCustomAnim)
        }

        var downX = 0f
        var downY = 0f
        var lastBoneDragX = 0f
        var lastBoneDragY = 0f
        var draggingBone = false
        var downTimeMs = 0L

        surfaceView.setOnTouchListener { _, event ->
            if (holder.isDestroyed) return@setOnTouchListener false
            val w = surfaceView.width.coerceAtLeast(1)
            val h = surfaceView.height.coerceAtLeast(1)
            val cfg = latestPlayback
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastBoneDragX = event.x
                    lastBoneDragY = event.y
                    downTimeMs = System.currentTimeMillis()
                    draggingBone = false
                    if (cfg.poseModeEnabled && cfg.poseDragToRotate && event.pointerCount == 1) {
                        val gizmoNorm = holder.lastGizmoNormPos
                        if (gizmoNorm != null) {
                            val gx = gizmoNorm.first * w
                            val gy = gizmoNorm.second * h
                            if (kotlin.math.hypot(event.x - gx, event.y - gy) <= 135f) {
                                draggingBone = true
                            }
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (draggingBone && event.pointerCount == 1 && cfg.poseModeEnabled) {
                        val dx = event.x - lastBoneDragX
                        val dy = event.y - lastBoneDragY
                        lastBoneDragX = event.x
                        lastBoneDragY = event.y
                        latestOnDragBone(dy * 0.42f, dx * 0.48f)
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    draggingBone = false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (draggingBone) {
                        draggingBone = false
                        return@setOnTouchListener true
                    }
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    val dt = System.currentTimeMillis() - downTimeMs
                    if (dx < 18f && dy < 18f && dt < 260L) {
                        if (cfg.poseModeEnabled) {
                            val asset = modelViewer.asset
                            if (asset != null) {
                                val eye = DoubleArray(3); val center = DoubleArray(3); val up = DoubleArray(3)
                                manipulator.getLookAt(eye, center, up)
                                val fovDeg = holder.resolveLiveVerticalFovDeg()
                                val picked = PoseAndGlbParser.findNearestManipulableBone(
                                    engine = engine,
                                    asset = asset,
                                    tapNormX = event.x / w.toFloat(),
                                    tapNormY = event.y / h.toFloat(),
                                    cameraEye = eye,
                                    cameraCenter = center,
                                    cameraUp = up,
                                    fovVerticalDeg = fovDeg,
                                    viewportAspect = w.toDouble() / h.toDouble(),
                                )
                                if (picked != null) {
                                    latestOnSelectBone(picked)
                                    return@setOnTouchListener true
                                }
                            }
                        }
                        val pickX = event.x.toInt().coerceIn(0, (surfaceView.width - 1).coerceAtLeast(0))
                        val pickY = (surfaceView.height - event.y.toInt()).coerceIn(0, (surfaceView.height - 1).coerceAtLeast(0))
                        modelViewer.view.pick(pickX, pickY, mainHandler) { result ->
                            if (!holder.isDestroyed && result.renderable != 0) {
                                latestOnTapPal()
                            }
                        }
                    }
                }
            }
            if (!draggingBone) {
                modelViewer.onTouchEvent(event)
            }
            true
        }

        val frameCallback = object : Choreographer.FrameCallback {
            private var lastFrameNanos = 0L

            override fun doFrame(frameTimeNanos: Long) {
                if (holder.isDestroyed) return
                choreographer.postFrameCallback(this)

                val dtSec = if (lastFrameNanos == 0L) {
                    0f
                } else {
                    ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
                }
                lastFrameNanos = frameTimeNanos

                val sample = holder.tickAnimationAndTransform(
                    cfg = latestPlayback,
                    customAnim = latestCustomAnim,
                    dtSec = dtSec,
                    captureSample = latestIsRecording,
                    onNonLoopFinished = { latestOnClipFinished() },
                )
                latestOnPoseGizmo(if (latestPlayback.poseModeEnabled) holder.lastGizmoNormPos else null)
                if (sample != null) {
                    latestOnRecordSample(sample)
                }
                modelViewer.render(frameTimeNanos)
            }
        }
        frameCallbackRef = frameCallback

        val observer = LifecycleEventObserver { _, event ->
            if (holder.isDestroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> choreographer.postFrameCallback(frameCallback)
                Lifecycle.Event.ON_PAUSE -> choreographer.removeFrameCallback(frameCallback)
                else -> Unit
            }
        }
        lifecycleObserverRef = observer
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            choreographer.postFrameCallback(frameCallback)
        }

        onDispose {
            onFrameSampleProviderReady(null)
            onPoseGizmoScreenPos(null)
            onSurfaceReady(null)
            surfaceView.removeOnAttachStateChangeListener(preDetachListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            choreographer.removeFrameCallback(frameCallback)
            surfaceView.setOnTouchListener(null)
            holder.cleanupOwnedResources(destroyModelViewerToo = true)
            holderState.value = null
        }
    }

    // Apply lighting updates & Studio rim light whenever preferences change
    LaunchedEffect(holderState.value, lightingProfile, studioRimLight) {
        val holder = holderState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        holder.lightRig.applyProfile(lightingProfile)
        holder.lightRig.setStudioRimEnabled(studioRimLight)
    }

    // Toggle subtle floor reference grid in Studio
    LaunchedEffect(holderState.value, playbackConfig.showGrid) {
        val holder = holderState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        if (playbackConfig.showGrid) {
            runCatchingCancellable {
                val buf = withContext(Dispatchers.IO) { assetCatalog.readAssetBytes("placeholders/prop_grid_reference.glb") }
                if (!holder.isDestroyed) {
                    holder.setGridBuffer(buf)
                }
            }
        } else {
            holder.clearGrid()
        }
    }

    // Load Pal .glb whenever selected Pal changes
    LaunchedEffect(holderState.value, pal?.id, pal?.localFilePath, pal?.assetPath) {
        val holder = holderState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val targetPal = pal ?: return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        runCatchingCancellable {
            val (buffer, eyeBmp) = withContext(Dispatchers.IO) {
                val pkgJob = async(Dispatchers.Default) {
                    FilamentShaderLibrary.prewarmEyeAndBrowPackages()
                }
                val buf = assetCatalog.readPalGlbBytes(targetPal)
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
                buf to decodedEye
            }
            if (holder.isDestroyed) {
                eyeBmp?.recycle()
                return@LaunchedEffect
            }

            holder.shaderLib.restoreOriginalMaterials(holder.modelViewer.asset)
            holder.shaderLib.clearCapturedMaterials()
            holder.modelViewer.destroyModel()
            holder.modelViewer.loadModelGlb(buffer)
            holder.modelViewer.transformToUnitCube(Float3(0f, 0.28f, 0f))
            holder.captureBaseTransform()
            val loaded = holder.modelViewer.asset
                ?: error("Filament failed to parse .glb asset.")
            val idleIdx = (0 until loaded.instance.animator.animationCount).firstOrNull {
                loaded.instance.animator.getAnimationName(it).contains("idle", ignoreCase = true)
            } ?: 0
            holder.resetAnimationClock(idleIdx)
            holder.shaderLib.captureOriginalMaterials(loaded)
            holder.shaderLib.installEyeAtlasMaterial(loaded, eyeBmp)
            eyeBmp?.recycle()

            if (shaderMode != ShaderVisualMode.PBR_NATIVE) {
                holder.shaderLib.applyShaderMode(
                    asset = loaded,
                    mode = shaderMode,
                    sunDirection = lightingProfile.sunDirection,
                    accentColorRgb = hexToRgbArray(targetPal.accentHex),
                )
            }

            val anim = loaded.instance.animator
            val names = (0 until anim.animationCount).map { idx ->
                anim.getAnimationName(idx).ifBlank { "Clip_${idx + 1}" }
            }
            val durations = (0 until anim.animationCount).map { idx ->
                anim.getAnimationDuration(idx)
            }
            val diag = FilamentLightingHelper.extractDiagnostics(
                pal = targetPal,
                asset = loaded,
                engine = holder.engine,
                loadDurationMs = System.currentTimeMillis() - t0,
            )
            latestOnModelLoaded(diag, names, durations)
        }.onFailure { err ->
            android.util.Log.e("GloopieAnimFlow", "Studio loadPal FAILED for ${targetPal.id}", err)
            if (!holder.isDestroyed) {
                latestOnModelError(targetPal.displayName, err.message ?: "Unknown load error")
            }
        }
    }

    // Re-apply shader preset immediately when ShaderVisualMode toggles
    LaunchedEffect(holderState.value, shaderMode, lightingProfile, pal?.id) {
        val holder = holderState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val asset = holder.modelViewer.asset ?: return@LaunchedEffect
        val targetPal = pal ?: return@LaunchedEffect
        if (shaderMode == ShaderVisualMode.PBR_NATIVE) return@LaunchedEffect
        holder.shaderLib.applyShaderMode(
            asset = asset,
            mode = shaderMode,
            sunDirection = lightingProfile.sunDirection,
            accentColorRgb = hexToRgbArray(targetPal.accentHex),
        )
    }

    val view = holderState.value?.surfaceView
    if (view != null) {
        AndroidView(
            modifier = modifier,
            factory = { view },
        )
    }
}

private class StudioViewerHolder(
    val surfaceView: SurfaceView,
    val engine: Engine,
    val modelViewer: ModelViewer,
    val manipulator: Manipulator,
    val lightRig: FilamentLightingHelper.SceneRig,
    val shaderLib: FilamentShaderLibrary,
    val extraMatProvider: UbershaderProvider,
    val extraLoader: AssetLoader,
    val extraResources: ResourceLoader,
) {
    var isDestroyed: Boolean = false
        private set

    private var gridAsset: FilamentAsset? = null
    private var baseTransform = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private var currentClipIndex = 0
    private var currentClipTimeSec = 0f
    private var currentClipLoop = true
    private var previousClipIndex = -1
    private var previousClipTimeSec = 0f
    private var previousClipLoop = true
    private var crossFadeElapsedSec = 0f
    private var activeCrossFadeDurationSec = 0.28f
    private var turntableAngleDeg = 0f
    private var studioClockSec = 0f
    private var recordClockSec = 0f
    private var customAnimTimeSec = 0f
    private var lastCustomAnimName: String? = null
    private var finishedNotifiedForCurrentPlay = false
    private var lastEffectiveBones: Map<String, FloatArray> = emptyMap()
    private var lastCombinedMatrix: FloatArray = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private var lastEyeU = 0f
    private var lastEyeV = 0f
    private var lastShowBrows = true

    @Volatile
    var lastGizmoNormPos: Pair<Float, Float>? = null
        private set

    fun resolveLiveVerticalFovDeg(): Double {
        return runCatching {
            modelViewer.camera.getFieldOfViewInDegrees(Camera.Fov.VERTICAL).toDouble()
        }.getOrDefault(45.0).takeIf { it in 10.0..120.0 } ?: 45.0
    }

    fun captureCurrentSample(
        cfg: PlaybackConfig,
        customAnim: PoseAndGlbParser.ParsedGlbAnimation?,
    ): RecordedFrameSample? {
        if (isDestroyed || modelViewer.asset == null) return null
        val eye = DoubleArray(3); val center = DoubleArray(3); val up = DoubleArray(3)
        manipulator.getLookAt(eye, center, up)
        return RecordedFrameSample(
            timeSec = 0f,
            palX = 0f,
            palY = 0f,
            palZ = 0f,
            palYawDeg = turntableAngleDeg,
            clipIndex = currentClipIndex,
            clipTimeSec = currentClipTimeSec,
            prevClipIndex = previousClipIndex,
            prevClipTimeSec = previousClipTimeSec,
            crossFadeAlpha = 1.0f,
            eyeUOffset = lastEyeU,
            eyeVOffset = lastEyeV,
            propAssetPath = null,
            propX = 0f,
            propY = 0f,
            propZ = 0f,
            propYawDeg = 0f,
            propClipTimeSec = 0f,
            cameraEye = floatArrayOf(eye[0].toFloat(), eye[1].toFloat(), eye[2].toFloat()),
            cameraCenter = floatArrayOf(center[0].toFloat(), center[1].toFloat(), center[2].toFloat()),
            cameraUp = floatArrayOf(up[0].toFloat(), up[1].toFloat(), up[2].toFloat()),
            hideBrows = !lastShowBrows,
            palScaleMultiplier = cfg.modelScaleMultiplier,
            morphWeights = cfg.morphWeights.toList(),
            rawPalMatrix = lastCombinedMatrix.copyOf(),
            cameraFovDeg = resolveLiveVerticalFovDeg(),
            poseFreezeFrame = cfg.poseModeEnabled,
            boneRotationsDeg = lastEffectiveBones.mapValues { (_, v) -> v.copyOf() },
        )
    }

    fun setGridBuffer(buffer: java.nio.Buffer) {
        if (isDestroyed) return
        clearGrid()
        val asset = extraLoader.createAsset(buffer) ?: return
        extraResources.loadResources(asset)
        asset.releaseSourceData()
        modelViewer.scene.addEntities(asset.entities)
        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            val m = FloatArray(16)
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, 0f, -0.36f, 0f)
            Matrix.scaleM(m, 0, 0.45f, 0.45f, 0.45f)
            tm.setTransform(rootInst, m)
        }
        gridAsset = asset
    }

    fun clearGrid() {
        gridAsset?.let { asset ->
            modelViewer.scene.removeEntities(asset.entities)
            extraLoader.destroyAsset(asset)
            gridAsset = null
        }
    }

    fun cleanupOwnedResources(destroyModelViewerToo: Boolean) {
        if (isDestroyed) return
        isDestroyed = true
        runCatching { clearGrid() }
        runCatching { extraResources.destroy() }
        runCatching { extraLoader.destroy() }
        runCatching { extraMatProvider.destroyMaterials() }
        runCatching { extraMatProvider.destroy() }
        runCatching { shaderLib.restoreOriginalMaterials(modelViewer.asset) }
        runCatching { modelViewer.destroyModel() }
        runCatching { shaderLib.destroy() }
        runCatching { lightRig.destroy() }
        if (destroyModelViewerToo) {
            runCatching { modelViewer.destroy() }
        }
    }

    fun captureBaseTransform() {
        if (isDestroyed) return
        val asset = modelViewer.asset ?: return
        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            tm.getTransform(rootInst, baseTransform)
        }
    }

    fun resetAnimationClock(initialIndex: Int = 0) {
        currentClipIndex = initialIndex
        currentClipTimeSec = 0f
        modelViewer.asset?.instance?.animator?.let { anim ->
            if (initialIndex in 0 until anim.animationCount) {
                anim.applyAnimation(initialIndex, 0f)
                anim.updateBoneMatrices()
            }
        }
        previousClipIndex = -1
        previousClipTimeSec = 0f
        previousClipLoop = true
        currentClipLoop = true
        crossFadeElapsedSec = 0f
        finishedNotifiedForCurrentPlay = false
    }

    fun tickAnimationAndTransform(
        cfg: PlaybackConfig,
        customAnim: PoseAndGlbParser.ParsedGlbAnimation?,
        dtSec: Float,
        captureSample: Boolean,
        onNonLoopFinished: () -> Unit,
    ): RecordedFrameSample? {
        if (isDestroyed) return null
        studioClockSec += dtSec
        if (captureSample) {
            recordClockSec += dtSec
        } else {
            recordClockSec = 0f
        }
        val asset = modelViewer.asset ?: return null
        val animator = asset.instance.animator

        // 1. Update model yaw/turntable/scale around origin cleanly
        if (cfg.autoTurntable) {
            turntableAngleDeg = (turntableAngleDeg + dtSec * 36f) % 360f
        } else {
            turntableAngleDeg = cfg.modelYawDegrees
        }

        val combined = FloatArray(16)
        val rotScale = FloatArray(16)
        Matrix.setIdentityM(rotScale, 0)
        Matrix.rotateM(rotScale, 0, turntableAngleDeg, 0f, 1f, 0f)
        Matrix.scaleM(rotScale, 0, cfg.modelScaleMultiplier, cfg.modelScaleMultiplier, cfg.modelScaleMultiplier)
        Matrix.multiplyMM(combined, 0, rotScale, 0, baseTransform, 0)
        lastCombinedMatrix = combined.copyOf()

        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            tm.setTransform(rootInst, combined)
        }

        val effectiveExpr = FilamentLightingHelper.resolveEffectiveEyeExpression(
            actionState = PetActionState.IDLE,
            overrideExpression = cfg.eyeExpression,
            autoBlinkEnabled = cfg.autoBlinkEnabled,
            clockSec = studioClockSec,
        )
        val showBrows = FilamentLightingHelper.shouldShowBrows(effectiveExpr)
        lastEyeU = effectiveExpr.uOffset
        lastEyeV = effectiveExpr.vOffset
        lastShowBrows = showBrows
        shaderLib.updateEyeAtlasOffset(effectiveExpr.uOffset, effectiveExpr.vOffset)
        shaderLib.updateBrowVisibility(showBrows)

        // 2. Drive Native Animator OR Custom Blender Animation + In-App Bone Poses
        val count = animator.animationCount
        var crossFadeAlpha = 1.0f
        if (count > 0) {
            val safeIndex = cfg.selectedClipIndex.coerceIn(0, count - 1)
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
                activeCrossFadeDurationSec = if (prevCompleted || !prevWasLoop) {
                    minOf(cfg.crossFadeDurationSec, 0.14f)
                } else {
                    cfg.crossFadeDurationSec
                }
            } else {
                currentClipLoop = cfg.loopEnabled
            }

            val duration = animator.getAnimationDuration(currentClipIndex).coerceAtLeast(0.05f)
            val scrub = cfg.manualNormalizedTime
            if (scrub != null) {
                currentClipTimeSec = scrub * duration
                finishedNotifiedForCurrentPlay = false
            } else if (cfg.isPlaying && !cfg.poseModeEnabled) {
                currentClipTimeSec += dtSec * cfg.playbackSpeed
                if (cfg.loopEnabled) {
                    currentClipTimeSec %= duration
                    finishedNotifiedForCurrentPlay = false
                } else if (currentClipTimeSec >= duration) {
                    currentClipTimeSec = duration
                    if (!finishedNotifiedForCurrentPlay) {
                        finishedNotifiedForCurrentPlay = true
                        onNonLoopFinished()
                    }
                }
            }

            animator.applyAnimation(currentClipIndex, currentClipTimeSec)

            if (previousClipIndex in 0 until count && activeCrossFadeDurationSec > 0.01f && customAnim == null) {
                crossFadeElapsedSec += dtSec
                if (crossFadeElapsedSec < activeCrossFadeDurationSec) {
                    val prevDur = animator.getAnimationDuration(previousClipIndex).coerceAtLeast(0.05f)
                    previousClipTimeSec = if (previousClipLoop) {
                        (previousClipTimeSec + dtSec * cfg.playbackSpeed) % prevDur
                    } else {
                        (previousClipTimeSec + dtSec * cfg.playbackSpeed).coerceAtMost(prevDur)
                    }
                    crossFadeAlpha = (crossFadeElapsedSec / activeCrossFadeDurationSec).coerceIn(0f, 1f)
                    animator.applyCrossFade(previousClipIndex, previousClipTimeSec, crossFadeAlpha)
                } else {
                    previousClipIndex = -1
                }
            }
        }

        val combinedBones = linkedMapOf<String, FloatArray>()
        if (customAnim != null) {
            if (lastCustomAnimName != customAnim.name) {
                lastCustomAnimName = customAnim.name
                customAnimTimeSec = 0f
            }
            val dur = customAnim.durationSec.coerceAtLeast(0.05f)
            val scrub = cfg.manualNormalizedTime
            if (scrub != null) {
                customAnimTimeSec = scrub * dur
            } else if (cfg.isPlaying && !cfg.poseModeEnabled) {
                customAnimTimeSec += dtSec * cfg.playbackSpeed
                if (cfg.loopEnabled) {
                    customAnimTimeSec %= dur
                } else {
                    customAnimTimeSec = customAnimTimeSec.coerceAtMost(dur)
                }
            }
            for ((boneName, track) in customAnim.tracksByBoneName) {
                combinedBones[boneName] = track.sampleQuaternion(customAnimTimeSec)
            }
        } else {
            lastCustomAnimName = null
        }

        for ((boneName, rotVals) in cfg.boneRotationsDeg) {
            combinedBones[boneName] = rotVals
        }
        lastEffectiveBones = combinedBones

        PoseAndGlbParser.applyBoneOverrides(engine, asset, combinedBones)
        if (count > 0 || asset.instance.skinCount > 0) {
            animator.updateBoneMatrices()
        }
        FilamentLightingHelper.applyMorphWeights(engine, asset, cfg.morphWeights)

        val eye = DoubleArray(3)
        val center = DoubleArray(3)
        val up = DoubleArray(3)
        manipulator.getLookAt(eye, center, up)
        val liveFov = resolveLiveVerticalFovDeg()

        lastGizmoNormPos = if (cfg.poseModeEnabled && surfaceView.width > 0 && surfaceView.height > 0) {
            val focusBone = if (cfg.selectedBoneGroup == PoseBoneGroup.SINGLE_BONE) {
                cfg.selectedSingleBoneName
            } else {
                cfg.selectedBoneGroup.boneNames.firstOrNull() ?: "head"
            }
            PoseAndGlbParser.projectBoneToScreenNormalized(
                engine = engine,
                asset = asset,
                boneName = focusBone,
                cameraEye = eye,
                cameraCenter = center,
                cameraUp = up,
                fovVerticalDeg = liveFov,
                viewportAspect = surfaceView.width.toDouble() / surfaceView.height.toDouble(),
            )
        } else {
            null
        }

        if (!captureSample) return null
        return RecordedFrameSample(
            timeSec = recordClockSec,
            palX = 0f,
            palY = 0f,
            palZ = 0f,
            palYawDeg = turntableAngleDeg,
            clipIndex = currentClipIndex,
            clipTimeSec = currentClipTimeSec,
            prevClipIndex = previousClipIndex,
            prevClipTimeSec = previousClipTimeSec,
            crossFadeAlpha = crossFadeAlpha,
            eyeUOffset = effectiveExpr.uOffset,
            eyeVOffset = effectiveExpr.vOffset,
            propAssetPath = null,
            propX = 0f,
            propY = 0f,
            propZ = 0f,
            propYawDeg = 0f,
            propClipTimeSec = 0f,
            cameraEye = floatArrayOf(eye[0].toFloat(), eye[1].toFloat(), eye[2].toFloat()),
            cameraCenter = floatArrayOf(center[0].toFloat(), center[1].toFloat(), center[2].toFloat()),
            cameraUp = floatArrayOf(up[0].toFloat(), up[1].toFloat(), up[2].toFloat()),
            hideBrows = !showBrows,
            palScaleMultiplier = cfg.modelScaleMultiplier,
            morphWeights = cfg.morphWeights.toList(),
            rawPalMatrix = combined.copyOf(),
            cameraFovDeg = liveFov,
            poseFreezeFrame = cfg.poseModeEnabled,
            boneRotationsDeg = combinedBones.mapValues { (_, v) -> v.copyOf() },
        )
    }
}

internal fun hexToRgbArray(argb: Long): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    return floatArrayOf(r, g, b)
}
