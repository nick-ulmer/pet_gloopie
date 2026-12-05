package com.example.pet_gloopie.render

import com.example.pet_gloopie.model.ShaderVisualMode
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.VertexBuffer
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.gltfio.FilamentAsset
import java.nio.ByteBuffer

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

    /**
     * Snapshot of original `gltfio` materials per `(entity, primitiveIndex)` so returning to
     * [ShaderVisualMode.PBR_NATIVE] restores exact original PBR textures & shading instantaneously.
     */
    private val originalMaterials = mutableMapOf<Int, MutableList<MaterialInstance>>()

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
                    rm.setMaterialInstanceAt(rInst, primIdx, origMat)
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
        val pkg = builder.build()
        check(pkg.isValid) { "Filament MaterialBuilder failed to compile material package." }
        val buf: ByteBuffer = pkg.buffer
        val mat = Material.Builder()
            .payload(buf, buf.remaining())
            .build(engine)
        compiledMaterials.add(mat)
        return mat
    }

    private fun destroyInstances(instances: List<MaterialInstance>) {
        if (isDestroyed) return
        instances.forEach { runCatching { engine.destroyMaterialInstance(it) } }
    }

    fun clearCapturedMaterials() {
        originalMaterials.clear()
        val old = activeOverrideInstances.toList()
        activeOverrideInstances.clear()
        destroyInstances(old)
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        originalMaterials.clear()
        activeOverrideInstances.forEach { runCatching { engine.destroyMaterialInstance(it) } }
        activeOverrideInstances.clear()
        compiledMaterials.forEach { runCatching { engine.destroyMaterial(it) } }
        compiledMaterials.clear()
        toonColorMaterial = null
        toonBasicMaterial = null
        rimColorMaterial = null
        rimBasicMaterial = null
        holoMaterial = null
    }
}
