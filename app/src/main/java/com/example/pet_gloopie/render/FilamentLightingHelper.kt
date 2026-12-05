package com.example.pet_gloopie.render

import android.opengl.Matrix
import com.example.pet_gloopie.game.SceneLightingProfile
import com.example.pet_gloopie.model.ModelDiagnostics
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetActionState
import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.View
import com.google.android.filament.gltfio.FilamentAsset
import kotlin.math.max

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
        }

        /**
         * Updates skybox color, directional key/fill lights, and Spherical Harmonics ambient IBL
         * to match [profile].
         */
        fun applyProfile(profile: SceneLightingProfile) {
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
            engine.lightManager.destroy(keyLightEntity)
            engine.lightManager.destroy(fillLightEntity)
            engine.entityManager.destroy(keyLightEntity)
            engine.entityManager.destroy(fillLightEntity)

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
        view.dithering = View.Dithering.TEMPORAL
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
    fun buildNormalizedGroundTransform(
        asset: FilamentAsset,
        targetExtentMeters: Float,
        worldOffsetX: Float = 0f,
        worldOffsetY: Float = 0f,
        worldOffsetZ: Float = 0f,
        yawDegrees: Float = 0f,
        preferVerticalSpan: Boolean = false,
    ): FloatArray {
        val box = asset.boundingBox
        val half = box.halfExtent
        val center = box.center
        val maxSpan = max(half[0] * 2f, max(half[1] * 2f, half[2] * 2f)).coerceAtLeast(1e-4f)
        val verticalSpan = (half[1] * 2f).coerceAtLeast(maxSpan * 0.45f)
        val referenceSpan = if (preferVerticalSpan) verticalSpan else maxSpan
        val scale = targetExtentMeters / referenceSpan
        val minY = center[1] - half[1]

        // Compose M = Translate(worldOffset) * RotateY(yaw) * Scale(s) * Translate(-centerX, -minY, -centerZ)
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, worldOffsetX, worldOffsetY, worldOffsetZ)
        if (yawDegrees != 0f) {
            Matrix.rotateM(m, 0, yawDegrees, 0f, 1f, 0f)
        }
        Matrix.scaleM(m, 0, scale, scale, scale)
        Matrix.translateM(m, 0, -center[0], -minY, -center[2])
        return m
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
    ): PalEyeExpression {
        if (overrideExpression != PalEyeExpression.AUTO) {
            return overrideExpression
        }

        val blinkCycle = clockSec % 4.0f
        val isNaturalBlink = autoBlinkEnabled && blinkCycle in 3.74f..3.88f

        return when {
            actionState == PetActionState.PICKED_UP -> PalEyeExpression.TEARY
            actionState == PetActionState.SLEEP -> PalEyeExpression.SLEEPY
            actionState == PetActionState.HAPPY || actionState == PetActionState.WAVE -> PalEyeExpression.HAPPY
            actionState == PetActionState.SPLASH || actionState == PetActionState.PLAY -> PalEyeExpression.FIERCE
            actionState == PetActionState.EAT -> PalEyeExpression.CALM
            isNaturalBlink -> PalEyeExpression.SLEEPY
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
