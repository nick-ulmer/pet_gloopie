package com.example.pet_gloopie.render

import android.graphics.Bitmap
import com.example.pet_gloopie.model.ShaderVisualMode
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.gltfio.FilamentAsset
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException

/**
 * Runs [block] and propagates coroutine [CancellationException]s instead of treating composed effect
 * cancellation as a runtime failure.
 */
internal inline fun <R> runCatchingCancellable(block: () -> R): Result<R> =
    runCatching(block).onFailure { err ->
        if (err is CancellationException) throw err
    }

/**
 * Runtime shader compiler & material override manager powered by `filamat-android` ([MaterialBuilder]).
 *
 * Filament GLSL fragment rules verified on physical Adreno GPUs:
 * - Always use [MaterialBuilder.Optimization.PERFORMANCE] (or `PREPROCESSOR`) rather than `NONE`
 *   so Filament strips internal `#if` macros and `GL_GOOGLE_cpp_style_line_directive` before
 *   handing GLSL to the mobile OpenGL ES driver.
 * - On [MaterialBuilder.Shading.LIT], `getWorldNormalVector()` and `getWorldViewVector()` are
 *   available after `prepareMaterial(material)`.
 * - `material.emissive = vec4(rgb, 1.0)` uses `w = 1.0` camera-exposure weight so stylized toon,
 *   rim, and holo highlights remain bright and crisp under `100,000 lux` daylight.
 */
class FilamentShaderLibrary(private val engine: Engine) {

    private val compiledMaterials = mutableListOf<Material>()
    private val activeOverrideInstances = mutableListOf<MaterialInstance>()
    private var isDestroyed = false

    private var toonColorMaterial: Material? = null
    private var toonBasicMaterial: Material? = null
    private var rimColorMaterial: Material? = null
    private var rimBasicMaterial: Material? = null
    private var holoMaterial: Material? = null
    private var eyeAtlasMaterial: Material? = null
    private var browMaskedMaterial: Material? = null
    private var hiddenBrowMaterial: Material? = null
    private var hiddenBrowInstance: MaterialInstance? = null
    private var lastBrowsVisible: Boolean? = null
    private var lastAppliedEyeU: Float = Float.NaN
    private var lastAppliedEyeV: Float = Float.NaN
    private var activeEyeAtlasTexture: Texture? = null
    private var activeEyeAtlasInstance: MaterialInstance? = null
    private var activeBrowMaskedInstance: MaterialInstance? = null
    private val eyeSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.REPEAT,
    )

    /**
     * Snapshot of original `gltfio` materials per `(entity, primitiveIndex)` so returning to
     * [ShaderVisualMode.PBR_NATIVE] restores exact original PBR textures & shading instantaneously.
     */
    private val originalMaterials = mutableMapOf<Int, MutableList<MaterialInstance>>()
    private val swappedEyeOriginals = mutableListOf<Triple<Int, Int, MaterialInstance>>()
    private val swappedBrowOriginals = mutableListOf<Triple<Int, Int, MaterialInstance>>()

    fun captureOriginalMaterials(asset: FilamentAsset) {
        if (isDestroyed) return
        originalMaterials.clear()
        val rm = engine.renderableManager
        for (entity in asset.renderableEntities) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val primCount = rm.getPrimitiveCount(rInst)
            val list = mutableListOf<MaterialInstance>()
            for (p in 0 until primCount) {
                list.add(rm.getMaterialInstanceAt(rInst, p))
            }
            originalMaterials[entity] = list
        }
    }

    fun applyShaderMode(
        asset: FilamentAsset,
        mode: ShaderVisualMode,
        sunDirection: FloatArray,
        accentColorRgb: FloatArray = floatArrayOf(0.28f, 0.76f, 1.0f),
    ) {
        if (isDestroyed) return
        if (originalMaterials.isEmpty()) {
            captureOriginalMaterials(asset)
        }

        val rm = engine.renderableManager
        val previousOverrides = activeOverrideInstances.toList()
        activeOverrideInstances.clear()

        if (mode == ShaderVisualMode.PBR_NATIVE) {
            for ((entity, mats) in originalMaterials) {
                val rInst = rm.getInstance(entity)
                if (rInst == 0) continue
                for ((primIdx, origMat) in mats.withIndex()) {
                    val eyeOverride = activeEyeAtlasInstance
                    val isSwappedEye = eyeOverride != null &&
                        swappedEyeOriginals.any { it.first == entity && it.second == primIdx }
                    val hideBrow = lastBrowsVisible == false &&
                        swappedBrowOriginals.any { it.first == entity && it.second == primIdx }
                    val targetMat = when {
                        isSwappedEye -> eyeOverride
                        hideBrow -> hiddenBrowInstance ?: origMat
                        else -> origMat
                    }
                    rm.setMaterialInstanceAt(rInst, primIdx, targetMat)
                }
            }
            destroyInstances(previousOverrides)
            return
        }

        for (entity in asset.renderableEntities) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val primCount = rm.getPrimitiveCount(rInst)
            for (p in 0 until primCount) {
                val attrs = rm.getEnabledAttributesAt(rInst, p)
                val hasVertexColor = attrs.contains(VertexBuffer.VertexAttribute.COLOR)
                val overrideMat = resolveOrBuildMaterial(mode, hasVertexColor) ?: continue

                val instance = overrideMat.createInstance()
                activeOverrideInstances.add(instance)

                when (mode) {
                    ShaderVisualMode.TOON_CEL -> {
                        instance.setParameter("sunDir", sunDirection[0], sunDirection[1], sunDirection[2])
                        if (!hasVertexColor) {
                            instance.setParameter("fallbackTint", accentColorRgb[0], accentColorRgb[1], accentColorRgb[2])
                        }
                    }
                    ShaderVisualMode.COZY_RIM_GLOW -> {
                        instance.setParameter("rimColor", 1.0f, 0.85f, 0.58f)
                        if (!hasVertexColor) {
                            instance.setParameter("fallbackTint", accentColorRgb[0], accentColorRgb[1], accentColorRgb[2])
                        }
                    }
                    ShaderVisualMode.AQUA_HOLO -> {
                        instance.setParameter("holoPrimary", 0.20f, 0.88f, 1.0f)
                        instance.setParameter("holoRim", 1.0f, 0.40f, 0.78f)
                    }
                    ShaderVisualMode.PBR_NATIVE -> Unit
                }

                rm.setMaterialInstanceAt(rInst, p, instance)
            }
        }

        destroyInstances(previousOverrides)
    }

    private fun resolveOrBuildMaterial(mode: ShaderVisualMode, hasVertexColor: Boolean): Material? {
        return runCatching {
            when (mode) {
                ShaderVisualMode.TOON_CEL -> {
                    if (hasVertexColor) {
                        toonColorMaterial ?: buildToonMaterial(useVertexColor = true).also { toonColorMaterial = it }
                    } else {
                        toonBasicMaterial ?: buildToonMaterial(useVertexColor = false).also { toonBasicMaterial = it }
                    }
                }
                ShaderVisualMode.COZY_RIM_GLOW -> {
                    if (hasVertexColor) {
                        rimColorMaterial ?: buildRimMaterial(useVertexColor = true).also { rimColorMaterial = it }
                    } else {
                        rimBasicMaterial ?: buildRimMaterial(useVertexColor = false).also { rimBasicMaterial = it }
                    }
                }
                ShaderVisualMode.AQUA_HOLO -> {
                    holoMaterial ?: buildHoloMaterial().also { holoMaterial = it }
                }
                ShaderVisualMode.PBR_NATIVE -> null
            }
        }.getOrNull()
    }

    private fun buildToonMaterial(useVertexColor: Boolean): Material {
        val colorExpr = if (useVertexColor) "getColor().rgb" else "materialParams.fallbackTint"
        val builder = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(MaterialBuilder.TargetApi.OPENGL)
            .optimization(MaterialBuilder.Optimization.PERFORMANCE)
            .name(if (useVertexColor) "GloopieToonColor" else "GloopieToonBasic")
            .shading(MaterialBuilder.Shading.LIT)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT3, "sunDir")

        if (useVertexColor) {
            builder.require(MaterialBuilder.VertexAttribute.COLOR)
        } else {
            builder.uniformParameter(MaterialBuilder.UniformType.FLOAT3, "fallbackTint")
        }

        val shader = """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec3 albedo = $colorExpr;
                vec3 n = normalize(getWorldNormalVector());
                vec3 v = normalize(getWorldViewVector());
                vec3 l = normalize(-materialParams.sunDir);
                float ndotl = dot(n, l);

                float shadowBand = smoothstep(-0.18, -0.04, ndotl);
                float highBand = smoothstep(0.45, 0.56, ndotl);
                float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.38;

                // emissive.a = 3.26 compensates Filament's default EV scaling (2^(w-3)/1.2 ≈ 1.0)
                vec3 boosted = pow(max(albedo, vec3(0.0001)), vec3(0.92));
                vec3 shadeColor = boosted * vec3(0.45, 0.55, 0.78);
                vec3 litColor = boosted * 1.02;
                vec3 celColor = mix(shadeColor, litColor, shadowBand);
                celColor += boosted * (highBand * 0.24) + vec3(0.80, 0.96, 1.0) * rim;

                material.baseColor = vec4(albedo * 0.04, 1.0);
                material.roughness = 0.95;
                material.metallic = 0.0;
                material.emissive = vec4(celColor, 3.26);
            }
        """.trimIndent()

        builder.material(shader)
        return compilePackage(builder)
    }

    private fun buildRimMaterial(useVertexColor: Boolean): Material {
        val colorExpr = if (useVertexColor) "getColor().rgb" else "materialParams.fallbackTint"
        val builder = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(MaterialBuilder.TargetApi.OPENGL)
            .optimization(MaterialBuilder.Optimization.PERFORMANCE)
            .name(if (useVertexColor) "GloopieRimColor" else "GloopieRimBasic")
            .shading(MaterialBuilder.Shading.LIT)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT3, "rimColor")

        if (useVertexColor) {
            builder.require(MaterialBuilder.VertexAttribute.COLOR)
        } else {
            builder.uniformParameter(MaterialBuilder.UniformType.FLOAT3, "fallbackTint")
        }

        val shader = """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec3 albedo = $colorExpr;
                vec3 n = normalize(getWorldNormalVector());
                vec3 v = normalize(getWorldViewVector());
                float fresnel = pow(1.0 - max(dot(n, v), 0.0), 2.3);

                material.baseColor = vec4(albedo, 1.0);
                material.roughness = 0.30;
                material.metallic = 0.04;
                material.emissive = vec4(materialParams.rimColor * fresnel * 0.72, 3.26);
            }
        """.trimIndent()

        builder.material(shader)
        return compilePackage(builder)
    }

    private fun buildHoloMaterial(): Material {
        val builder = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(MaterialBuilder.TargetApi.OPENGL)
            .optimization(MaterialBuilder.Optimization.PERFORMANCE)
            .name("GloopieHolo")
            .shading(MaterialBuilder.Shading.LIT)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT3, "holoPrimary")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT3, "holoRim")
            .material(
                """
                void material(inout MaterialInputs material) {
                    prepareMaterial(material);
                    vec3 n = normalize(getWorldNormalVector());
                    vec3 v = normalize(getWorldViewVector());
                    vec3 pos = getWorldPosition();

                    float fresnel = pow(1.0 - max(dot(n, v), 0.0), 1.8);
                    float stripe = 0.60 + 0.40 * sin(pos.y * 44.0);
                    vec3 col = mix(materialParams.holoPrimary * 0.45, materialParams.holoRim, fresnel) * stripe;

                    material.baseColor = vec4(materialParams.holoPrimary * 0.12, 1.0);
                    material.roughness = 0.25;
                    material.metallic = 0.15;
                    material.emissive = vec4(col, 3.26);
                }
                """.trimIndent()
            )
        return compilePackage(builder)
    }

    private fun compilePackage(builder: MaterialBuilder): Material {
        val bytes = compilePackageToBytes(builder)
        return buildMaterialFromBytes(bytes)
    }

    private fun buildMaterialFromBytes(bytes: ByteArray): Material {
        val direct = ByteBuffer.allocateDirect(bytes.size)
        direct.put(bytes)
        direct.rewind()
        val mat = Material.Builder()
            .payload(direct, bytes.size)
            .build(engine)
        compiledMaterials.add(mat)
        return mat
    }

    private fun destroyInstances(instances: List<MaterialInstance>) {
        if (isDestroyed) return
        instances.forEach { runCatching { engine.destroyMaterialInstance(it) } }
    }

    fun clearCapturedMaterials() {
        restoreOriginalMaterials(null)
    }

    /**
     * Restores every glTF-owned [MaterialInstance] onto [asset] and destroys any custom override or
     * eye-atlas material instances so `AssetLoader.destroyAsset(...)` and
     * `materialProvider.destroyMaterials()` never see leaked or foreign instances.
     */
    fun restoreOriginalMaterials(asset: FilamentAsset?) {
        if (isDestroyed) return
        val rm = engine.renderableManager

        for ((entity, primIdx, origMat) in swappedEyeOriginals) {
            val rInst = rm.getInstance(entity)
            if (rInst != 0 && primIdx < rm.getPrimitiveCount(rInst)) {
                rm.setMaterialInstanceAt(rInst, primIdx, origMat)
            }
        }
        swappedEyeOriginals.clear()

        for ((entity, primIdx, origMat) in swappedBrowOriginals) {
            val rInst = rm.getInstance(entity)
            if (rInst != 0 && primIdx < rm.getPrimitiveCount(rInst)) {
                rm.setMaterialInstanceAt(rInst, primIdx, origMat)
            }
        }
        swappedBrowOriginals.clear()
        lastBrowsVisible = null
        lastAppliedEyeU = Float.NaN
        lastAppliedEyeV = Float.NaN

        for ((entity, mats) in originalMaterials) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val count = rm.getPrimitiveCount(rInst)
            for ((primIdx, origMat) in mats.withIndex()) {
                if (primIdx < count) {
                    rm.setMaterialInstanceAt(rInst, primIdx, origMat)
                }
            }
        }
        if (asset != null && originalMaterials.isEmpty()) {
            // Nothing additional to restore
        }
        originalMaterials.clear()

        val old = activeOverrideInstances.toList()
        activeOverrideInstances.clear()
        destroyInstances(old)
        activeEyeAtlasInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
        activeEyeAtlasInstance = null
        activeBrowMaskedInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
        activeBrowMaskedInstance = null
        lastAppliedEyeU = Float.NaN
        lastAppliedEyeV = Float.NaN
        lastBrowsVisible = null
        activeEyeAtlasTexture?.let { runCatching { engine.destroyTexture(it) } }
        activeEyeAtlasTexture = null
    }

    /**
     * Instantiates the pre-compiled eye/brow materials on the active [Engine] (<1ms when
     * [prewarmEyeAndBrowPackages] has already compiled bytecode on a background thread).
     */
    fun prewarmEyeAndBrowMaterials() {
        if (isDestroyed) return
        if (eyeAtlasMaterial == null) {
            eyeAtlasMaterial = buildEyeAtlasMaterial()
        }
        if (browMaskedMaterial == null) {
            browMaskedMaterial = buildBrowMaskedMaterial()
        }
        if (hiddenBrowInstance == null) {
            val mat = hiddenBrowMaterial ?: buildHiddenBrowMaterial().also { hiddenBrowMaterial = it }
            hiddenBrowInstance = mat.createInstance()
        }
    }

    /**
     * Installs our custom PBR-Native alpha-masked UV-offset shader onto Palworld's 2x4 eye
     * primitive (`MI_OctopusGirl_Eye` / `_Neutral_Eye`) so Gloopie blinks and changes mood
     * expressions smoothly without breaking PBR body/brow textures.
     */
    fun installEyeAtlasMaterial(asset: FilamentAsset, eyeBitmap: Bitmap?): MaterialInstance? {
        if (isDestroyed || eyeBitmap == null) return null
        swappedBrowOriginals.clear()
        lastBrowsVisible = null
        lastAppliedEyeU = 0.0f
        lastAppliedEyeV = 0.0f

        val rm = engine.renderableManager
        for (entity in asset.renderableEntities) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val primCount = rm.getPrimitiveCount(rInst)
            for (p in 0 until primCount) {
                val currentMat = rm.getMaterialInstanceAt(rInst, p)
                val matName = currentMat.name
                if (matName.contains("brow", ignoreCase = true) || matName.contains("lash", ignoreCase = true)) {
                    swappedBrowOriginals.add(Triple(entity, p, currentMat))
                }
            }
        }

        if (swappedBrowOriginals.isNotEmpty()) {
            val browMat = browMaskedMaterial ?: buildBrowMaskedMaterial().also { browMaskedMaterial = it }
            val browInst = browMat.createInstance()
            browInst.setParameter("uvOffset", 0.0f, 0.0f)
            activeBrowMaskedInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
            activeBrowMaskedInstance = browInst
            for ((entity, p, _) in swappedBrowOriginals) {
                val rInst = rm.getInstance(entity)
                if (rInst != 0 && p < rm.getPrimitiveCount(rInst)) {
                    rm.setMaterialInstanceAt(rInst, p, browInst)
                }
            }
        }

        val targetEyeMi = asset.instance.materialInstances.firstOrNull { mi ->
            mi.name.contains("eye", ignoreCase = true)
        } ?: return null

        val targetName = targetEyeMi.name
        for (entity in asset.renderableEntities) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val primCount = rm.getPrimitiveCount(rInst)
            for (p in 0 until primCount) {
                val currentMat = rm.getMaterialInstanceAt(rInst, p)
                if (currentMat.name == targetName) {
                    val mat = eyeAtlasMaterial ?: buildEyeAtlasMaterial().also { eyeAtlasMaterial = it }
                    val tex = Texture.Builder()
                        .width(eyeBitmap.width)
                        .height(eyeBitmap.height)
                        .levels(0xFF)
                        .sampler(Texture.Sampler.SAMPLER_2D)
                        .format(Texture.InternalFormat.SRGB8_A8)
                        .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
                        .build(engine)
                    TextureHelper.setBitmap(engine, tex, 0, eyeBitmap)
                    tex.generateMipmaps(engine)

                    val inst = mat.createInstance()
                    inst.setParameter("eyeMap", tex, eyeSampler)
                    inst.setParameter("uvOffset", 0.0f, 0.0f)

                    if (currentMat != activeEyeAtlasInstance) {
                        swappedEyeOriginals.add(Triple(entity, p, currentMat))
                    }
                    rm.setMaterialInstanceAt(rInst, p, inst)
                    activeEyeAtlasTexture?.let { runCatching { engine.destroyTexture(it) } }
                    activeEyeAtlasInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
                    activeEyeAtlasTexture = tex
                    activeEyeAtlasInstance = inst
                    return inst
                }
            }
        }
        return null
    }

    fun updateEyeAtlasOffset(uOffset: Float, vOffset: Float) {
        if (isDestroyed) return
        if (uOffset == lastAppliedEyeU && vOffset == lastAppliedEyeV) return
        lastAppliedEyeU = uOffset
        lastAppliedEyeV = vOffset
        activeEyeAtlasInstance?.setParameter("uvOffset", uOffset, vOffset)
        activeBrowMaskedInstance?.setParameter("uvOffset", uOffset, vOffset)
    }

    /**
     * Shows or hides Palworld's separate lash/brow primitive (`MI_OctopusGirl_Brow`) so Happy,
     * Wink, and Dizzy sprites never draw redundant open-eye lashes on top.
     */
    fun updateBrowVisibility(visible: Boolean) {
        if (isDestroyed || swappedBrowOriginals.isEmpty()) return
        if (lastBrowsVisible == visible) return
        lastBrowsVisible = visible
        val rm = engine.renderableManager
        val hiddenInst = if (!visible) {
            hiddenBrowInstance ?: buildHiddenBrowMaterial().also {
                hiddenBrowMaterial = it
                hiddenBrowInstance = it.createInstance()
            }.let { hiddenBrowInstance!! }
        } else {
            null
        }
        val shownInst = activeBrowMaskedInstance
        for ((entity, primIdx, origMat) in swappedBrowOriginals) {
            val rInst = rm.getInstance(entity)
            if (rInst != 0 && primIdx < rm.getPrimitiveCount(rInst)) {
                rm.setMaterialInstanceAt(rInst, primIdx, hiddenInst ?: shownInst ?: origMat)
            }
        }
    }

    private fun buildBrowMaskedMaterial(): Material {
        val bytes = synchronized(packageLock) {
            cachedBrowMaskedPackageBytes ?: compilePackageToBytes(createBrowMaskedMaterialBuilder())
                .also { cachedBrowMaskedPackageBytes = it }
        }
        return buildMaterialFromBytes(bytes)
    }

    private fun buildHiddenBrowMaterial(): Material {
        val bytes = synchronized(packageLock) {
            cachedHiddenBrowPackageBytes ?: compilePackageToBytes(createHiddenBrowMaterialBuilder())
                .also { cachedHiddenBrowPackageBytes = it }
        }
        return buildMaterialFromBytes(bytes)
    }

    private fun buildEyeAtlasMaterial(): Material {
        val bytes = synchronized(packageLock) {
            cachedEyeAtlasPackageBytes ?: compilePackageToBytes(createEyeAtlasMaterialBuilder())
                .also { cachedEyeAtlasPackageBytes = it }
        }
        return buildMaterialFromBytes(bytes)
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        originalMaterials.clear()
        activeOverrideInstances.forEach { runCatching { engine.destroyMaterialInstance(it) } }
        activeOverrideInstances.clear()
        activeEyeAtlasInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
        activeEyeAtlasInstance = null
        activeBrowMaskedInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
        activeBrowMaskedInstance = null
        lastAppliedEyeU = Float.NaN
        lastAppliedEyeV = Float.NaN
        lastBrowsVisible = null
        activeEyeAtlasTexture?.let { runCatching { engine.destroyTexture(it) } }
        activeEyeAtlasTexture = null
        hiddenBrowInstance?.let { runCatching { engine.destroyMaterialInstance(it) } }
        hiddenBrowInstance = null
        compiledMaterials.forEach { runCatching { engine.destroyMaterial(it) } }
        compiledMaterials.clear()
        toonColorMaterial = null
        toonBasicMaterial = null
        rimColorMaterial = null
        rimBasicMaterial = null
        holoMaterial = null
        eyeAtlasMaterial = null
        browMaskedMaterial = null
        hiddenBrowMaterial = null
    }

    companion object {
        private val packageLock = Any()

        @Volatile
        private var cachedEyeAtlasPackageBytes: ByteArray? = null

        @Volatile
        private var cachedBrowMaskedPackageBytes: ByteArray? = null

        @Volatile
        private var cachedHiddenBrowPackageBytes: ByteArray? = null

        /**
         * Pre-compiles Filament material bytecode on a background thread so UI startup and viewport
         * transitions never block the Main Thread on `MaterialBuilder.build()`.
         */
        fun prewarmEyeAndBrowPackages() {
            synchronized(packageLock) {
                if (cachedEyeAtlasPackageBytes == null) {
                    cachedEyeAtlasPackageBytes = compilePackageToBytes(createEyeAtlasMaterialBuilder())
                }
                if (cachedBrowMaskedPackageBytes == null) {
                    cachedBrowMaskedPackageBytes = compilePackageToBytes(createBrowMaskedMaterialBuilder())
                }
                if (cachedHiddenBrowPackageBytes == null) {
                    cachedHiddenBrowPackageBytes = compilePackageToBytes(createHiddenBrowMaterialBuilder())
                }
            }
        }

        private fun compilePackageToBytes(builder: MaterialBuilder): ByteArray {
            val pkg = builder.build()
            check(pkg.isValid) { "Filament MaterialBuilder failed to compile material package." }
            val buf: ByteBuffer = pkg.buffer.duplicate()
            val bytes = ByteArray(buf.remaining())
            buf.get(bytes)
            return bytes
        }

        private fun createBrowMaskedMaterialBuilder(): MaterialBuilder =
            MaterialBuilder()
                .platform(MaterialBuilder.Platform.MOBILE)
                .targetApi(MaterialBuilder.TargetApi.OPENGL)
                .optimization(MaterialBuilder.Optimization.PERFORMANCE)
                .name("GloopieBrowUv1Mask")
                .shading(MaterialBuilder.Shading.LIT)
                .blending(MaterialBuilder.BlendingMode.MASKED)
                .maskThreshold(0.5f)
                .doubleSided(true)
                .require(MaterialBuilder.VertexAttribute.UV1)
                .uniformParameter(MaterialBuilder.UniformType.FLOAT2, "uvOffset")
                .material(
                    """
                    void material(inout MaterialInputs material) {
                        prepareMaterial(material);
                        vec2 uv1 = vec2(getUV1().x, 1.0 - getUV1().y);
                        vec2 cell = materialParams.uvOffset;
                        float inCell = step(cell.x - 0.002, uv1.x) * step(uv1.x, cell.x + 0.502) *
                                       step(cell.y - 0.002, uv1.y) * step(uv1.y, cell.y + 0.252);
                        material.baseColor = vec4(0.0, 0.0, 0.0, inCell);
                        material.roughness = 1.0;
                        material.metallic = 0.0;
                        material.reflectance = 0.0;
                    }
                    """.trimIndent()
                )

        private fun createHiddenBrowMaterialBuilder(): MaterialBuilder =
            MaterialBuilder()
                .platform(MaterialBuilder.Platform.MOBILE)
                .targetApi(MaterialBuilder.TargetApi.OPENGL)
                .optimization(MaterialBuilder.Optimization.PERFORMANCE)
                .name("GloopieHiddenBrow")
                .shading(MaterialBuilder.Shading.UNLIT)
                .blending(MaterialBuilder.BlendingMode.MASKED)
                .maskThreshold(0.5f)
                .material(
                    """
                    void material(inout MaterialInputs material) {
                        prepareMaterial(material);
                        material.baseColor = vec4(0.0);
                    }
                    """.trimIndent()
                )

        private fun createEyeAtlasMaterialBuilder(): MaterialBuilder =
            MaterialBuilder()
                .platform(MaterialBuilder.Platform.MOBILE)
                .targetApi(MaterialBuilder.TargetApi.OPENGL)
                .optimization(MaterialBuilder.Optimization.PERFORMANCE)
                .name("GloopieEyePbrAtlas")
                .shading(MaterialBuilder.Shading.LIT)
                .blending(MaterialBuilder.BlendingMode.MASKED)
                .maskThreshold(0.3333f)
                .doubleSided(true)
                .require(MaterialBuilder.VertexAttribute.UV0)
                .samplerParameter(
                    MaterialBuilder.SamplerType.SAMPLER_2D,
                    MaterialBuilder.SamplerFormat.FLOAT,
                    MaterialBuilder.ParameterPrecision.DEFAULT,
                    "eyeMap",
                )
                .uniformParameter(MaterialBuilder.UniformType.FLOAT2, "uvOffset")
                .material(
                    """
                    void material(inout MaterialInputs material) {
                        prepareMaterial(material);
                        vec2 uv = vec2(getUV0().x, 1.0 - getUV0().y) + materialParams.uvOffset;
                        vec4 tex = texture(materialParams_eyeMap, uv);
                        material.baseColor = tex;
                        material.roughness = 0.15;
                        material.metallic = 0.0;
                    }
                    """.trimIndent()
                )
    }
}
