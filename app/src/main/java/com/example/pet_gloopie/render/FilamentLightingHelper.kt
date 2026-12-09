package com.example.pet_gloopie.render

import android.opengl.Matrix
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.CaptureResolutionPreset
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.NormalizedCropRect
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetActionState
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.View
import com.google.android.filament.gltfio.FilamentAsset
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * Shared Google Filament utilities used across both the [FilamentStudioViewport] and
 * [PetWorldFilamentViewport] prototypes.
 *
 * Explains Filament-specific graphics concepts clearly for Kotlin developers:
 * - **IndirectLight (IBL)**: Filament uses physically-based ambient sky+ground lighting. When
 *   no pre-baked `.ktx` cubemap is supplied, we pass a 3-band Spherical Harmonics array
 *   (`9` RGB triplets = `27` floats) to `IndirectLight.Builder.irradiance(3, sh)` so shaded
 *   surfaces receive warm sky tint from above and soft bounced color from below instead of
 *   crushed black shadows.
 * - **ToneMapping / ColorGrading**: We enable Filament's ACES/Filmic tone mapping and bloom-free
 *   crisp post-processing so bright Palworld-style colors pop cleanly on phone OLED screens.
 */
object FilamentLightingHelper {

    /**
     * Holds the Filament scene lighting entities owned by a viewport so they can be updated
     * dynamically (e.g., when switching Morning / Daylight / Sunset / Night) and destroyed cleanly.
     */
    class SceneRig(
        val engine: Engine,
        val scene: Scene,
    ) {
        val keyLightEntity: Int = engine.entityManager.create()
        val fillLightEntity: Int = engine.entityManager.create()
        val rimLightEntity: Int = engine.entityManager.create()
        private var rimLightEnabled: Boolean = false
        private var transparentSkyboxMode: Boolean = false
        private var lastProfile: SceneLightingProfile? = null
        var indirectLight: IndirectLight? = null
            private set
        var skybox: Skybox? = null
            private set

        init {
            // Key directional sun/moon light with shadow casting enabled
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(1.0f, 0.98f, 0.94f)
                .intensity(105_000f)
                .direction(-0.35f, -0.88f, -0.32f)
                .castShadows(true)
                .build(engine, keyLightEntity)
            scene.addEntity(keyLightEntity)

            // Soft opposing cool/sky fill light (no shadows) to keep back tentacles readable
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(0.75f, 0.88f, 1.0f)
                .intensity(24_000f)
                .direction(0.55f, -0.35f, 0.75f)
                .castShadows(false)
                .build(engine, fillLightEntity)
            scene.addEntity(fillLightEntity)

            // Studio rim backlight (0 intensity by default; enabled cleanly in high-res / Studio Rim mode)
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(0.84f, 0.94f, 1.0f)
                .intensity(0f)
                .direction(-0.45f, -0.22f, 0.86f)
                .castShadows(false)
                .build(engine, rimLightEntity)
            scene.addEntity(rimLightEntity)
        }

        fun setStudioRimEnabled(enabled: Boolean) {
            rimLightEnabled = enabled
            val lm = engine.lightManager
            val rimInst = lm.getInstance(rimLightEntity)
            if (rimInst != 0) {
                lm.setIntensity(rimInst, if (enabled) 42_000f else 0f)
            }
        }

        fun setTransparentBackdrop(transparent: Boolean) {
            transparentSkyboxMode = transparent
            if (transparent) {
                scene.skybox = null
                skybox?.let { engine.destroySkybox(it) }
                skybox = null
            } else if (skybox == null && lastProfile != null) {
                applyProfile(lastProfile!!)
            }
        }

        /**
         * Updates skybox color, directional key/fill lights, and Spherical Harmonics ambient IBL
         * to match [profile].
         */
        fun applyProfile(profile: SceneLightingProfile) {
            lastProfile = profile
            val lm = engine.lightManager

            val keyInst = lm.getInstance(keyLightEntity)
            if (keyInst != 0) {
                lm.setDirection(
                    keyInst,
                    profile.sunDirection[0],
                    profile.sunDirection[1],
                    profile.sunDirection[2],
                )
                lm.setColor(
                    keyInst,
                    profile.sunColorRgb[0],
                    profile.sunColorRgb[1],
                    profile.sunColorRgb[2],
                )
                lm.setIntensity(keyInst, profile.sunIntensityLux)
            }

            val fillInst = lm.getInstance(fillLightEntity)
            if (fillInst != 0) {
                if (profile.isNight) {
                    lm.setColor(fillInst, 0.42f, 0.58f, 0.95f)
                    lm.setIntensity(fillInst, 14_000f)
                } else {
                    lm.setColor(fillInst, 0.78f, 0.90f, 1.0f)
                    lm.setIntensity(fillInst, 24_000f)
                }
            }

            // Rebuild 3-band Spherical Harmonics IndirectLight (27 floats = 9 RGB SH coefficients).
            // Band 0 = overall ambient average; Band 1 (Y) = sky-vs-ground vertical gradient.
            val skyR = ((profile.skyTopColorHex shr 16) and 0xFF) / 255f
            val skyG = ((profile.skyTopColorHex shr 8) and 0xFF) / 255f
            val skyB = (profile.skyTopColorHex and 0xFF) / 255f

            val botR = ((profile.skyBottomColorHex shr 16) and 0xFF) / 255f
            val botG = ((profile.skyBottomColorHex shr 8) and 0xFF) / 255f
            val botB = (profile.skyBottomColorHex and 0xFF) / 255f

            val avgR = (skyR + botR) * 0.5f
            val avgG = (skyG + botG) * 0.5f
            val avgB = (skyB + botB) * 0.5f

            val shBands = FloatArray(27).apply {
                // L0 (DC ambient)
                this[0] = avgR * 0.92f
                this[1] = avgG * 0.92f
                this[2] = avgB * 0.92f
                // L1_-1 (Y vertical sky/ground gradient)
                this[3] = (skyR - botR) * 0.35f
                this[4] = (skyG - botG) * 0.35f
                this[5] = (skyB - botB) * 0.35f
                // Remaining directional lobes kept gentle for balanced omnidirectional fill
                this[6] = 0.04f; this[7] = 0.04f; this[8] = 0.05f
                this[9] = 0.03f; this[10] = 0.03f; this[11] = 0.04f
            }

            val oldIndirect = indirectLight
            val newIndirect = IndirectLight.Builder()
                .irradiance(3, shBands)
                .intensity(profile.indirectIntensity)
                .build(engine)
            scene.indirectLight = newIndirect
            indirectLight = newIndirect
            oldIndirect?.let { engine.destroyIndirectLight(it) }

            val oldSkybox = skybox
            if (transparentSkyboxMode) {
                scene.skybox = null
                skybox = null
                oldSkybox?.let { engine.destroySkybox(it) }
                return
            }
            val newSkybox = Skybox.Builder()
                .color(
                    linearize(botR * 0.72f + skyR * 0.28f),
                    linearize(botG * 0.72f + skyG * 0.28f),
                    linearize(botB * 0.72f + skyB * 0.28f),
                    1.0f,
                )
                .build(engine)
            scene.skybox = newSkybox
            skybox = newSkybox
            oldSkybox?.let { engine.destroySkybox(it) }
        }

        fun destroy() {
            scene.remove(keyLightEntity)
            scene.remove(fillLightEntity)
            scene.remove(rimLightEntity)
            engine.lightManager.destroy(keyLightEntity)
            engine.lightManager.destroy(fillLightEntity)
            engine.lightManager.destroy(rimLightEntity)
            engine.entityManager.destroy(keyLightEntity)
            engine.entityManager.destroy(fillLightEntity)
            engine.entityManager.destroy(rimLightEntity)

            scene.indirectLight = null
            indirectLight?.let { engine.destroyIndirectLight(it) }
            indirectLight = null

            scene.skybox = null
            skybox?.let { engine.destroySkybox(it) }
            skybox = null
        }

        private fun linearize(srgb: Float): Float {
            return if (srgb <= 0.04045f) srgb / 12.92f else Math.pow(((srgb + 0.055) / 1.055), 2.4).toFloat()
        }
    }

    /**
     * Applies crisp mobile-friendly quality defaults on a Filament [View].
     */
    fun configureMobileView(view: View) {
        view.isPostProcessingEnabled = true
        view.isShadowingEnabled = true
        view.shadowType = View.ShadowType.PCF
        view.antiAliasing = View.AntiAliasing.FXAA
        // Avoid TEMPORAL dithering on tiled mobile GPUs (prevents tile-seam flicker on startup asset swaps)
        view.dithering = View.Dithering.NONE
    }

    /**
     * Applies high-fidelity offline photo & video rendering settings (4x MSAA, SSAO, soft PCSS
     * shadows, HDR ACES quality, and clean alpha cutout when [isTransparent] is true).
     */
    fun configureHighQualityView(
        view: View,
        isTransparent: Boolean,
        highQuality: Boolean,
        msaaSampleCount: Int = 4,
        enableDepthOfField: Boolean = false,
    ) {
        view.isPostProcessingEnabled = true
        view.blendMode = if (isTransparent) View.BlendMode.TRANSLUCENT else View.BlendMode.OPAQUE
        view.isShadowingEnabled = true
        view.antiAliasing = View.AntiAliasing.FXAA
        view.dithering = View.Dithering.TEMPORAL

        if (highQuality) {
            view.shadowType = View.ShadowType.PCSS
            view.softShadowOptions = View.SoftShadowOptions().apply {
                penumbraScale = 1.25f
                penumbraRatioScale = 1.15f
            }
            view.renderQuality = View.RenderQuality().apply {
                hdrColorBuffer = View.QualityLevel.HIGH
            }
            view.dynamicResolutionOptions = View.DynamicResolutionOptions().apply {
                enabled = false
            }
            view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply {
                enabled = msaaSampleCount > 1
                sampleCount = msaaSampleCount
            }
            view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply {
                enabled = true
                radius = 0.28f
                intensity = 0.70f
                power = 1.1f
                quality = View.QualityLevel.HIGH
            }
            view.bloomOptions = View.BloomOptions().apply {
                // Keep bloom off on alpha-transparent renders to prevent edge fringe halos
                enabled = !isTransparent
                strength = 0.055f
                quality = View.QualityLevel.HIGH
            }
            view.depthOfFieldOptions = View.DepthOfFieldOptions().apply {
                enabled = enableDepthOfField && !isTransparent
                maxApertureDiameter = 0.011f
                cocScale = 1.0f
            }
        } else {
            view.shadowType = View.ShadowType.PCF
            view.bloomOptions = View.BloomOptions().apply { enabled = false }
            view.depthOfFieldOptions = View.DepthOfFieldOptions().apply { enabled = false }
        }
    }

    /**
     * Computes exact offscreen pixel dimensions from [resolutionPreset] and framing rect aspect,
     * preserving native aspect ratio (rounded to multiples of 16 for hardware H.264 compatibility).
     */
    fun computeCaptureDimensions(
        aspectRatio: Float,
        preset: CaptureResolutionPreset,
        maxEdgeCapPx: Int = 4096,
    ): Pair<Int, Int> {
        val safeAspect = aspectRatio.coerceIn(0.35f, 2.5f)
        val rawW: Int
        val rawH: Int
        if (safeAspect <= 1.0f) {
            rawW = preset.baseShortEdgePx
            rawH = (rawW / safeAspect).roundToInt()
        } else {
            rawH = preset.baseShortEdgePx
            rawW = (rawH * safeAspect).roundToInt()
        }
        val scaleDown = max(rawW, rawH).toFloat() / maxEdgeCapPx.toFloat()
        val finalW = if (scaleDown > 1f) (rawW / scaleDown).roundToInt() else rawW
        val finalH = if (scaleDown > 1f) (rawH / scaleDown).roundToInt() else rawH
        val alignedW = ((finalW + 8) and 0xFFFFFFF0.toInt()).coerceIn(256, maxEdgeCapPx)
        val alignedH = ((finalH + 8) and 0xFFFFFFF0.toInt()).coerceIn(256, maxEdgeCapPx)
        return alignedW to alignedH
    }

    /**
     * Applies an exact asymmetric perspective frustum matching [cropRect] inside the live viewport,
     * so captured photos and videos render native higher-resolution 3D pixels for the selected box
     * instead of cropping/stretching afterwards.
     */
    fun applySubFrustumProjection(
        camera: Camera,
        verticalFovDeg: Double,
        screenAspect: Double,
        cropRect: NormalizedCropRect,
        near: Double = 0.05,
        far: Double = 120.0,
    ) {
        val safeAspect = screenAspect.coerceIn(0.25, 4.0)
        val halfH = near * tan(Math.toRadians(verticalFovDeg) * 0.5)
        val halfW = halfH * safeAspect
        val left = -halfW + 2.0 * halfW * cropRect.left.toDouble()
        val right = -halfW + 2.0 * halfW * cropRect.right.toDouble()
        val top = halfH - 2.0 * halfH * cropRect.top.toDouble()
        val bottom = halfH - 2.0 * halfH * cropRect.bottom.toDouble()
        camera.setProjection(Camera.Projection.PERSPECTIVE, left, right, bottom, top, near, far)
    }

    /**
     * Normalizes any loaded [FilamentAsset] so its feet rest cleanly at `y = 0.0`, horizontally
     * centered at `(x = 0, z = 0)` plus optional offsets, and scaled so its tallest/widest axis
     * fits [targetExtentMeters].
     *
     * Why this is critical for Palworld / Unreal exports:
     * Unreal Engine exports often arrive 100x too large (centimeters -> meters) or with an offset
     * root pivot. Normalizing against `asset.boundingBox` keeps Gloopie consistent on screen!
     */
    data class CachedGroundMetrics(
        val centerX: Float,
        val minY: Float,
        val centerZ: Float,
        val verticalSpan: Float,
        val maxSpan: Float,
    )

    fun extractGroundMetrics(asset: FilamentAsset): CachedGroundMetrics {
        val box = asset.boundingBox
        val half = box.halfExtent
        val center = box.center
        val maxSpan = max(half[0] * 2f, max(half[1] * 2f, half[2] * 2f)).coerceAtLeast(1e-4f)
        val verticalSpan = (half[1] * 2f).coerceAtLeast(maxSpan * 0.45f)
        return CachedGroundMetrics(
            centerX = center[0],
            minY = center[1] - half[1],
            centerZ = center[2],
            verticalSpan = verticalSpan,
            maxSpan = maxSpan,
        )
    }

    fun writeNormalizedGroundTransform(
        metrics: CachedGroundMetrics,
        targetExtentMeters: Float,
        worldOffsetX: Float = 0f,
        worldOffsetY: Float = 0f,
        worldOffsetZ: Float = 0f,
        yawDegrees: Float = 0f,
        preferVerticalSpan: Boolean = false,
        outMatrix: FloatArray,
    ): FloatArray {
        val referenceSpan = if (preferVerticalSpan) metrics.verticalSpan else metrics.maxSpan
        val scale = targetExtentMeters / referenceSpan
        Matrix.setIdentityM(outMatrix, 0)
        Matrix.translateM(outMatrix, 0, worldOffsetX, worldOffsetY, worldOffsetZ)
        if (yawDegrees != 0f) {
            Matrix.rotateM(outMatrix, 0, yawDegrees, 0f, 1f, 0f)
        }
        Matrix.scaleM(outMatrix, 0, scale, scale, scale)
        Matrix.translateM(outMatrix, 0, -metrics.centerX, -metrics.minY, -metrics.centerZ)
        return outMatrix
    }

    fun buildNormalizedGroundTransform(
        asset: FilamentAsset,
        targetExtentMeters: Float,
        worldOffsetX: Float = 0f,
        worldOffsetY: Float = 0f,
        worldOffsetZ: Float = 0f,
        yawDegrees: Float = 0f,
        preferVerticalSpan: Boolean = false,
        outMatrix: FloatArray = FloatArray(16),
    ): FloatArray {
        return writeNormalizedGroundTransform(
            metrics = extractGroundMetrics(asset),
            targetExtentMeters = targetExtentMeters,
            worldOffsetX = worldOffsetX,
            worldOffsetY = worldOffsetY,
            worldOffsetZ = worldOffsetZ,
            yawDegrees = yawDegrees,
            preferVerticalSpan = preferVerticalSpan,
            outMatrix = outMatrix,
        )
    }

    /**
     * Collects diagnostic telemetry from a loaded [FilamentAsset] for the Inspector sheet.
     */
    fun extractDiagnostics(
        pal: PalAssetOption,
        asset: FilamentAsset,
        engine: Engine,
        loadDurationMs: Long,
    ): ModelDiagnostics {
        val animator = asset.instance.animator
        val clipNames = (0 until animator.animationCount).map { idx ->
            animator.getAnimationName(idx).ifBlank { "Clip_${idx + 1}" }
        }
        val rm = engine.renderableManager
        val renderables = asset.renderableEntities
        var morphCount = 0
        val morphNames = mutableListOf<String>()
        val seenMorphNames = HashSet<String>()
        for (entity in renderables) {
            val inst = rm.getInstance(entity)
            if (inst != 0) {
                morphCount += rm.getMorphTargetCount(inst)
                for (name in asset.getMorphTargetNames(entity)) {
                    val trimmed = name.ifBlank { "Morph_${morphNames.size + 1}" }
                    if (seenMorphNames.add(trimmed)) {
                        morphNames.add(trimmed)
                    }
                }
            }
        }
        var totalJoints = 0
        val skinCount = asset.instance.skinCount
        for (s in 0 until skinCount) {
            totalJoints += asset.instance.getJointCountAt(s)
        }

        val half = asset.boundingBox.halfExtent
        val extent = max(half[0] * 2f, max(half[1] * 2f, half[2] * 2f))

        return ModelDiagnostics(
            sourceLabel = pal.localFilePath ?: pal.assetPath ?: pal.displayName,
            isPlaceholder = pal.isPlaceholder,
            entityCount = asset.entities.size,
            renderableCount = renderables.size,
            animationCount = animator.animationCount,
            jointCount = totalJoints,
            morphTargetCount = morphCount,
            boundingExtentMeters = extent,
            clipNames = clipNames,
            morphTargetNames = morphNames,
            loadDurationMs = loadDurationMs,
            errorMessage = null,
        )
    }

    /**
     * Applies user-specified shape-key / morph-target weights across every morphable primitive
     * inside [asset] whenever non-empty weights are provided by the Studio sliders.
     */
    fun applyMorphWeights(
        engine: Engine,
        asset: FilamentAsset,
        weightsByGlobalIndex: List<Float>,
    ) {
        if (weightsByGlobalIndex.isEmpty()) return
        val rm = engine.renderableManager
        val globalNames = buildList {
            val seen = HashSet<String>()
            for (entity in asset.renderableEntities) {
                for (raw in asset.getMorphTargetNames(entity)) {
                    val name = raw.ifBlank { "Morph_${size + 1}" }
                    if (seen.add(name)) add(name)
                }
            }
        }
        for (entity in asset.renderableEntities) {
            val inst = rm.getInstance(entity)
            if (inst == 0) continue
            val count = rm.getMorphTargetCount(inst)
            if (count <= 0) continue
            val entityNames = asset.getMorphTargetNames(entity)
            val entityWeights = FloatArray(count) { localIdx ->
                val rawName = entityNames.getOrNull(localIdx)
                val mappedIdx = if (!rawName.isNullOrBlank()) {
                    globalNames.indexOf(rawName).takeIf { it >= 0 } ?: localIdx
                } else {
                    localIdx
                }
                weightsByGlobalIndex.getOrElse(mappedIdx) { 0f }.coerceIn(0f, 1f)
            }
            rm.setMorphWeights(inst, entityWeights)
        }
    }

    /**
     * Resolves active [PalEyeExpression] based on explicit Studio override or dynamic World mood + blink.
     */
    fun resolveEffectiveEyeExpression(
        actionState: PetActionState,
        overrideExpression: PalEyeExpression,
        autoBlinkEnabled: Boolean,
        clockSec: Float,
        moodStat: Float = 80f,
        energyStat: Float = 80f,
    ): PalEyeExpression {
        if (overrideExpression != PalEyeExpression.AUTO) {
            return overrideExpression
        }

        val blinkCycle = clockSec % 4.0f
        val isNaturalBlink = autoBlinkEnabled && blinkCycle in 3.80f..3.94f

        return when {
            actionState == PetActionState.PICKED_UP -> PalEyeExpression.TEARY
            actionState == PetActionState.SLEEP -> PalEyeExpression.SLEEPY
            actionState == PetActionState.HAPPY ||
                actionState == PetActionState.WAVE ||
                actionState == PetActionState.PLAY ||
                actionState == PetActionState.SPLASH -> PalEyeExpression.HAPPY
            actionState == PetActionState.ATTACK -> PalEyeExpression.FIERCE
            actionState == PetActionState.EAT -> if (isNaturalBlink) PalEyeExpression.SLEEPY else PalEyeExpression.NORMAL
            isNaturalBlink -> PalEyeExpression.SLEEPY
            // Use open half-lidded CALM eyes when tired while awake so eyes never stay stuck shut outside SLEEP
            actionState == PetActionState.IDLE && energyStat < 25f -> PalEyeExpression.CALM
            actionState == PetActionState.IDLE && moodStat < 35f -> PalEyeExpression.CALM
            else -> PalEyeExpression.NORMAL
        }
    }

    /**
     * Eyelashes/brows (`MI_OctopusGirl_Brow`) stay visible for Normal/Calm/Focused/Sleepy/Teary,
     * and are hidden cleanly for Happy, Wink, and Dizzy expressions.
     */
    fun shouldShowBrows(expression: PalEyeExpression): Boolean {
        return expression != PalEyeExpression.HAPPY &&
            expression != PalEyeExpression.WINK &&
            expression != PalEyeExpression.DIZZY
    }

    /**
     * Resolves `(uOffset, vOffset)` in Palworld's 2x4 eye expression sprite atlas based on
     * explicit Studio override or dynamic World mood + natural blinking.
     */
    fun resolveEyeExpressionOffset(
        actionState: PetActionState,
        overrideExpression: PalEyeExpression,
        autoBlinkEnabled: Boolean,
        clockSec: Float,
    ): Pair<Float, Float> {
        val expr = resolveEffectiveEyeExpression(actionState, overrideExpression, autoBlinkEnabled, clockSec)
        return expr.uOffset to expr.vOffset
    }
}
