package com.example.pet_gloopie.render

import android.annotation.SuppressLint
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
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PlaybackConfig
import com.example.pet_gloopie.model.ShaderVisualMode
import com.google.android.filament.Engine
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.Float3
import com.google.android.filament.utils.Manipulator
import com.google.android.filament.utils.ModelViewer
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
    onSurfaceReady: (SurfaceView?) -> Unit,
    onModelLoaded: (ModelDiagnostics, List<String>, List<Float>) -> Unit,
    onModelLoadError: (String, String) -> Unit,
    onTapPal: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val assetCatalog = remember(context) { AssetCatalog(context) }

    val latestPlayback by rememberUpdatedState(playbackConfig)
    val latestOnTapPal by rememberUpdatedState(onTapPal)
    val latestOnModelLoaded by rememberUpdatedState(onModelLoaded)
    val latestOnModelError by rememberUpdatedState(onModelLoadError)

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
        // Explicitly frame the unit-cube model at origin (0, 0.15, 0) instead of ModelViewer's
        // default (0, 0, -4) so turntable rotation pivots cleanly in place and Gloopie stays
        // framed in the open portrait area above the bottom Studio dock.
        val manipulator = Manipulator.Builder()
            .targetPosition(0f, -0.22f, 0f)
            .orbitHomePosition(0.35f, 0.85f, 4.2f)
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

        val holder = StudioViewerHolder(
            surfaceView = surfaceView,
            engine = engine,
            modelViewer = modelViewer,
            lightRig = lightRig,
            shaderLib = shaderLib,
        )
        holderRef = holder
        holderState.value = holder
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
                        modelViewer.view.pick(pickX, pickY, mainHandler) { result ->
                            if (!holder.isDestroyed && result.renderable != 0) {
                                latestOnTapPal()
                            }
                        }
                    }
                }
            }
            modelViewer.onTouchEvent(event)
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

                holder.tickAnimationAndTransform(latestPlayback, dtSec)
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
            onSurfaceReady(null)
            surfaceView.removeOnAttachStateChangeListener(preDetachListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            choreographer.removeFrameCallback(frameCallback)
            surfaceView.setOnTouchListener(null)
            holder.cleanupOwnedResources(destroyModelViewerToo = true)
            holderState.value = null
        }
    }

    // Apply lighting updates whenever TimeOfDayMode changes
    LaunchedEffect(holderState.value, lightingProfile) {
        val holder = holderState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        holder.lightRig.applyProfile(lightingProfile)
    }

    // Load Pal .glb whenever selected Pal changes
    LaunchedEffect(holderState.value, pal?.id, pal?.localFilePath, pal?.assetPath) {
        val holder = holderState.value ?: return@LaunchedEffect
        if (holder.isDestroyed) return@LaunchedEffect
        val targetPal = pal ?: return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        runCatching {
            val buffer = assetCatalog.readPalGlbBytes(targetPal)
            if (holder.isDestroyed) return@LaunchedEffect

            holder.shaderLib.clearCapturedMaterials()
            holder.modelViewer.destroyModel()
            holder.modelViewer.loadModelGlb(buffer)
            holder.modelViewer.transformToUnitCube(Float3(0f, 0.18f, 0f))
            holder.captureBaseTransform()
            holder.resetAnimationClock()

            val loaded = holder.modelViewer.asset
                ?: error("Filament failed to parse .glb asset.")
            holder.shaderLib.captureOriginalMaterials(loaded)
            holder.shaderLib.applyShaderMode(
                asset = loaded,
                mode = shaderMode,
                sunDirection = lightingProfile.sunDirection,
                accentColorRgb = hexToRgbArray(targetPal.accentHex),
            )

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
    val lightRig: FilamentLightingHelper.SceneRig,
    val shaderLib: FilamentShaderLibrary,
) {
    var isDestroyed: Boolean = false
        private set

    private var baseTransform = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private var currentClipIndex = 0
    private var currentClipTimeSec = 0f
    private var previousClipIndex = -1
    private var previousClipTimeSec = 0f
    private var crossFadeElapsedSec = 0f
    private var turntableAngleDeg = 0f

    fun cleanupOwnedResources(destroyModelViewerToo: Boolean) {
        if (isDestroyed) return
        isDestroyed = true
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

    fun resetAnimationClock() {
        currentClipIndex = 0
        currentClipTimeSec = 0f
        previousClipIndex = -1
        previousClipTimeSec = 0f
        crossFadeElapsedSec = 0f
    }

    fun tickAnimationAndTransform(cfg: PlaybackConfig, dtSec: Float) {
        if (isDestroyed) return
        val asset = modelViewer.asset ?: return
        val animator = asset.instance.animator

        // 1. Update model yaw/turntable/scale around origin cleanly
        if (cfg.autoTurntable) {
            turntableAngleDeg = (turntableAngleDeg + dtSec * 36f) % 360f
        } else {
            turntableAngleDeg = cfg.modelYawDegrees
        }

        val tm = engine.transformManager
        val rootInst = tm.getInstance(asset.root)
        if (rootInst != 0) {
            val combined = FloatArray(16)
            val rotScale = FloatArray(16)
            Matrix.setIdentityM(rotScale, 0)
            Matrix.rotateM(rotScale, 0, turntableAngleDeg, 0f, 1f, 0f)
            Matrix.scaleM(rotScale, 0, cfg.modelScaleMultiplier, cfg.modelScaleMultiplier, cfg.modelScaleMultiplier)
            Matrix.multiplyMM(combined, 0, rotScale, 0, baseTransform, 0)
            tm.setTransform(rootInst, combined)
        }

        // 2. Drive Animator with smooth crossfade blending
        val count = animator.animationCount
        if (count <= 0) return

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
                // Filament applyCrossFade: alpha = 1.0 preserves current animation, 0.0 shows previous
                val alpha = (crossFadeElapsedSec / cfg.crossFadeDurationSec).coerceIn(0f, 1f)
                animator.applyCrossFade(previousClipIndex, previousClipTimeSec, alpha)
            } else {
                previousClipIndex = -1
            }
        }

        animator.updateBoneMatrices()
    }
}

internal fun hexToRgbArray(argb: Long): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    return floatArrayOf(r, g, b)
}
