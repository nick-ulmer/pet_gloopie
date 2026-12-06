package com.example.pet_gloopie.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import com.example.pet_gloopie.animation.PoseAndGlbParser
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.model.CaptureSettings
import com.example.pet_gloopie.model.NormalizedCropRect
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.RecordedTimeline
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.Texture
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

/**
 * Shared headless Filament offscreen rendering session backing BOTH:
 * - High-resolution Photo snapshots (`720p..4K` PNGs, opaque or true RGBA transparent)
 * - Deterministic 30 FPS H.264 MP4 and 20 FPS RGBA Animated WebP videos
 *
 * Applies the exact sub-frustum [NormalizedCropRect] projection from the user's framing rectangle,
 * 4x MSAA, SSAO contact shadows, soft PCSS shadows, optional Studio 3-point rim light, Depth-of-Field,
 * and bone pose / Blender track overrides.
 */
class HeadlessFilamentCaptureSession(
    private val assetCatalog: AssetCatalog,
    private val timeline: RecordedTimeline,
    val outputWidth: Int,
    val outputHeight: Int,
) : AutoCloseable {

    private val settings: CaptureSettings = timeline.captureSettings
    private val transparent: Boolean = settings.transparentBackground

    private val pboThread = HandlerThread("GloopieCapturePbo").apply { start() }
    private val pboHandler = Handler(pboThread.looper)

    val engine: Engine = Engine.create()
    val renderer: Renderer = engine.createRenderer()
    val scene = engine.createScene()
    val view = engine.createView()
    private val cameraEntity = engine.entityManager.create()
    val camera: Camera = engine.createCamera(cameraEntity)
    private val swapChain: SwapChain
    private val materialProvider = UbershaderProvider(engine)
    private val assetLoader = AssetLoader(engine, materialProvider, EntityManager.get())
    private val resourceLoader = ResourceLoader(engine)
    private val lightRig = FilamentLightingHelper.SceneRig(engine, scene)
    private val shaderLib = FilamentShaderLibrary(engine)

    private var envAsset: FilamentAsset? = null
    private var palAsset: FilamentAsset? = null
    private var propAsset: FilamentAsset? = null
    private var gridAsset: FilamentAsset? = null
    private var fpHandsAsset: FilamentAsset? = null
    private var buddyAvatarAsset: FilamentAsset? = null
    private var heldItemAsset: FilamentAsset? = null
    private var loadedHeldItemPath: String? = null
    private var loadedPropPath: String? = null
    private val permanentStationAssets = mutableListOf<FilamentAsset>()

    private val rgbaBuffer: ByteBuffer = ByteBuffer.allocateDirect(outputWidth * outputHeight * 4)
    private var currentFovDeg: Double = -1.0

    init {
        view.scene = scene
        view.camera = camera
        view.viewport = Viewport(0, 0, outputWidth, outputHeight)

        val msaaSupported = settings.highQualityRender && SwapChain.isMSAASwapChainSupported(engine, 4)
        FilamentLightingHelper.configureHighQualityView(
            view = view,
            isTransparent = transparent,
            highQuality = settings.highQualityRender,
            msaaSampleCount = if (msaaSupported) 4 else 1,
            enableDepthOfField = settings.depthOfFieldEnabled,
        )

        var baseFlags = SwapChainFlags.CONFIG_READABLE
        if (transparent) {
            baseFlags = baseFlags or SwapChainFlags.CONFIG_TRANSPARENT
        }
        val preferredFlags = if (msaaSupported) baseFlags or SwapChainFlags.CONFIG_MSAA_4_SAMPLES else baseFlags
        swapChain = runCatching {
            engine.createSwapChain(outputWidth, outputHeight, preferredFlags)
        }.getOrElse {
            engine.createSwapChain(outputWidth, outputHeight, baseFlags)
        }

        if (transparent) {
            renderer.clearOptions = Renderer.ClearOptions().apply {
                clear = true
                discard = false
                setClearColor(0.0, 0.0, 0.0, 0.0)
            }
            lightRig.setTransparentBackdrop(true)
        }

        val lighting = PetGameEngine.resolveLighting(timeline.timeOfDayMode)
        lightRig.applyProfile(lighting)
        lightRig.setStudioRimEnabled(settings.studioRimLight)

        preloadStaticSceneAssets()
    }

    private fun preloadStaticSceneAssets() {
        val tm = engine.transformManager
        val envPath = if (transparent) null else timeline.environment?.glbAssetPath
        if (envPath != null) {
            runCatching {
                val buf = assetCatalog.readAssetBytes(envPath)
                assetLoader.createAsset(buf)?.let { env ->
                    envAsset = env
                    resourceLoader.loadResources(env)
                    env.releaseSourceData()
                    scene.addEntities(env.entities)
                }
            }
            val stationSpecs = listOf(
                Triple(-2.35f, -1.55f, "props/pal_bed_primitive.glb" to (1.45f to 22f)),
                Triple(-1.05f, -2.15f, "props/japanese_cushion.glb" to (1.00f to -16f)),
                Triple(2.05f, 1.75f, "placeholders/prop_water_pool_placeholder.glb" to (2.35f to 0f)),
            )
            for ((sx, sz, pathScale) in stationSpecs) {
                val (rawPath, extentYaw) = pathScale
                runCatching {
                    val resolved = assetCatalog.resolvePropAssetPath(rawPath)
                    val buf = assetCatalog.readAssetBytes(resolved)
                    assetLoader.createAsset(buf)?.let { st ->
                        resourceLoader.loadResources(st)
                        st.releaseSourceData()
                        scene.addEntities(st.entities)
                        permanentStationAssets.add(st)
                        val rInst = tm.getInstance(st.root)
                        if (rInst != 0) {
                            tm.setTransform(
                                rInst,
                                FilamentLightingHelper.buildNormalizedGroundTransform(
                                    asset = st,
                                    targetExtentMeters = extentYaw.first,
                                    worldOffsetX = sx,
                                    worldOffsetY = 0f,
                                    worldOffsetZ = sz,
                                    yawDegrees = extentYaw.second,
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (timeline.showGrid && !transparent) {
            runCatching {
                val buf = assetCatalog.readAssetBytes("placeholders/prop_grid_reference.glb")
                assetLoader.createAsset(buf)?.let { g ->
                    resourceLoader.loadResources(g)
                    g.releaseSourceData()
                    scene.addEntities(g.entities)
                    gridAsset = g
                    val rInst = tm.getInstance(g.root)
                    if (rInst != 0 && timeline.environment?.glbAssetPath == null) {
                        val m = FloatArray(16)
                        Matrix.setIdentityM(m, 0)
                        Matrix.translateM(m, 0, 0f, -0.36f, 0f)
                        Matrix.scaleM(m, 0, 0.45f, 0.45f, 0.45f)
                        tm.setTransform(rInst, m)
                    }
                }
            }
        }

        if (!transparent && timeline.samples.any { it.fpHandsMatrix != null }) {
            runCatching {
                val buf = assetCatalog.readAssetBytes("placeholders/avatar_fp_hands_placeholder.glb")
                assetLoader.createAsset(buf)?.let { h ->
                    resourceLoader.loadResources(h)
                    h.releaseSourceData()
                    scene.addEntities(h.entities)
                    fpHandsAsset = h
                }
            }
        }
        if (!transparent && timeline.samples.any { it.buddyAvatarMatrix != null }) {
            runCatching {
                val buf = assetCatalog.readAssetBytes("placeholders/avatar_companion_placeholder.glb")
                assetLoader.createAsset(buf)?.let { a ->
                    resourceLoader.loadResources(a)
                    a.releaseSourceData()
                    scene.addEntities(a.entities)
                    buddyAvatarAsset = a
                }
            }
        }

        // Load active Pal & Eye Atlas shader
        val palBuf = assetCatalog.readPalGlbBytes(timeline.pal)
        val pal = assetLoader.createAsset(palBuf)
            ?: throw IllegalStateException("Could not load Pal GLB in headless capture renderer.")
        palAsset = pal
        resourceLoader.loadResources(pal)
        pal.releaseSourceData()
        scene.addEntities(pal.entities)
        shaderLib.captureOriginalMaterials(pal)
        val eyePath = assetCatalog.resolveEyeAtlasPath(timeline.pal.id)
        if (eyePath != null) {
            val eyeBmp = runCatching {
                val eyeBuf = assetCatalog.readAssetBytes(eyePath)
                val eyeBytes = ByteArray(eyeBuf.remaining())
                eyeBuf.get(eyeBytes)
                val opts = BitmapFactory.Options().apply { inPremultiplied = false }
                BitmapFactory.decodeByteArray(eyeBytes, 0, eyeBytes.size, opts)
            }.getOrNull()
            runCatching { shaderLib.installEyeAtlasMaterial(pal, eyeBmp) }
            eyeBmp?.recycle()
        }
    }

    /**
     * Renders a single [sample] into [rgbaOut] (`outputWidth * outputHeight * 4` bytes, top-down RGBA).
     */
    fun renderSampleToRgba(sample: RecordedFrameSample, frameNanos: Long, rgbaOut: ByteArray) {
        val screenAspect = timeline.viewportWidthPx.toDouble() / timeline.viewportHeightPx.coerceAtLeast(1).toDouble()
        if (kotlin.math.abs(sample.cameraFovDeg - currentFovDeg) > 0.01) {
            currentFovDeg = sample.cameraFovDeg
            FilamentLightingHelper.applySubFrustumProjection(
                camera = camera,
                verticalFovDeg = sample.cameraFovDeg,
                screenAspect = screenAspect,
                cropRect = timeline.cropRect,
                near = 0.05,
                far = 120.0,
            )
        }

        camera.lookAt(
            sample.cameraEye[0].toDouble(), sample.cameraEye[1].toDouble(), sample.cameraEye[2].toDouble(),
            sample.cameraCenter[0].toDouble(), sample.cameraCenter[1].toDouble(), sample.cameraCenter[2].toDouble(),
            sample.cameraUp[0].toDouble(), sample.cameraUp[1].toDouble(), sample.cameraUp[2].toDouble(),
        )

        if (settings.depthOfFieldEnabled && !transparent) {
            val dx = sample.cameraEye[0] - sample.palX
            val dy = sample.cameraEye[1] - (sample.palY + 0.55f)
            val dz = sample.cameraEye[2] - sample.palZ
            val dist = hypot(dx, hypot(dy, dz)).coerceIn(0.6f, 20f)
            camera.focusDistance = dist
        }

        val tm = engine.transformManager
        palAsset?.let { pAsset ->
            val rootInst = tm.getInstance(pAsset.root)
            if (rootInst != 0) {
                val m = sample.rawPalMatrix ?: FilamentLightingHelper.buildNormalizedGroundTransform(
                    asset = pAsset,
                    targetExtentMeters = 1.08f * sample.palScaleMultiplier,
                    worldOffsetX = sample.palX,
                    worldOffsetY = sample.palY,
                    worldOffsetZ = sample.palZ,
                    yawDegrees = sample.palYawDeg,
                    preferVerticalSpan = true,
                )
                tm.setTransform(rootInst, m)
            }
            val anim = pAsset.instance.animator
            if (anim.animationCount > 0) {
                val idx = sample.clipIndex.coerceIn(0, anim.animationCount - 1)
                anim.applyAnimation(idx, sample.clipTimeSec)
                if (sample.prevClipIndex in 0 until anim.animationCount && sample.crossFadeAlpha < 0.99f) {
                    anim.applyCrossFade(sample.prevClipIndex, sample.prevClipTimeSec, sample.crossFadeAlpha)
                }
                PoseAndGlbParser.applyBoneOverrides(engine, pAsset, sample.boneRotationsDeg)
                anim.updateBoneMatrices()
            } else {
                PoseAndGlbParser.applyBoneOverrides(engine, pAsset, sample.boneRotationsDeg)
                if (pAsset.instance.skinCount > 0) anim.updateBoneMatrices()
            }
            FilamentLightingHelper.applyMorphWeights(engine, pAsset, sample.morphWeights)
            shaderLib.updateEyeAtlasOffset(sample.eyeUOffset, sample.eyeVOffset)
            shaderLib.updateBrowVisibility(!sample.hideBrows)
        }

        val hiddenOffscreen = FloatArray(16).apply {
            Matrix.setIdentityM(this, 0)
            Matrix.translateM(this, 0, 0f, -50f, 0f)
        }
        fpHandsAsset?.let { h ->
            val rInst = tm.getInstance(h.root)
            if (rInst != 0) tm.setTransform(rInst, sample.fpHandsMatrix ?: hiddenOffscreen)
        }
        buddyAvatarAsset?.let { av ->
            val rInst = tm.getInstance(av.root)
            if (rInst != 0) tm.setTransform(rInst, sample.buddyAvatarMatrix ?: hiddenOffscreen)
        }

        if (sample.heldItemAssetPath != loadedHeldItemPath) {
            heldItemAsset?.let { old ->
                scene.removeEntities(old.entities)
                assetLoader.destroyAsset(old)
                heldItemAsset = null
            }
            loadedHeldItemPath = sample.heldItemAssetPath
            val heldPath = loadedHeldItemPath
            if (heldPath != null && !transparent) {
                val resolvedHeld = assetCatalog.resolvePropAssetPath(heldPath)
                runCatching {
                    val buf = assetCatalog.readAssetBytes(resolvedHeld)
                    assetLoader.createAsset(buf)?.let { item ->
                        resourceLoader.loadResources(item)
                        item.releaseSourceData()
                        scene.addEntities(item.entities)
                        heldItemAsset = item
                    }
                }
            }
        }
        heldItemAsset?.let { held ->
            val rInst = tm.getInstance(held.root)
            if (rInst != 0) tm.setTransform(rInst, sample.heldItemMatrix ?: hiddenOffscreen)
        }

        if (sample.propAssetPath != loadedPropPath) {
            propAsset?.let { old ->
                scene.removeEntities(old.entities)
                assetLoader.destroyAsset(old)
                propAsset = null
            }
            loadedPropPath = sample.propAssetPath
            val targetPropPath = loadedPropPath
            if (targetPropPath != null) {
                val resolved = assetCatalog.resolvePropAssetPath(targetPropPath)
                runCatching {
                    val buf = assetCatalog.readAssetBytes(resolved)
                    assetLoader.createAsset(buf)?.let { p ->
                        resourceLoader.loadResources(p)
                        p.releaseSourceData()
                        scene.addEntities(p.entities)
                        propAsset = p
                    }
                }
            }
        }
        propAsset?.let { prop ->
            val anim = prop.instance.animator
            if (anim.animationCount > 0) {
                val d = anim.getAnimationDuration(0).coerceAtLeast(0.1f)
                anim.applyAnimation(0, sample.propClipTimeSec % d)
                anim.updateBoneMatrices()
            }
            val rootInst = tm.getInstance(prop.root)
            if (rootInst != 0) {
                val isBed = loadedPropPath?.contains("bed", ignoreCase = true) == true
                val isCushion = loadedPropPath?.contains("cushion", ignoreCase = true) == true
                val isCake = loadedPropPath?.contains("cake", ignoreCase = true) == true
                val isSphere = loadedPropPath?.contains("ball", ignoreCase = true) == true ||
                    loadedPropPath?.contains("sphere", ignoreCase = true) == true
                val m = FilamentLightingHelper.buildNormalizedGroundTransform(
                    asset = prop,
                    targetExtentMeters = when {
                        isBed -> 1.35f
                        isCushion -> 0.96f
                        isCake -> 0.38f
                        isSphere -> 0.25f
                        else -> 0.28f
                    },
                    worldOffsetX = sample.propX,
                    worldOffsetY = sample.propY,
                    worldOffsetZ = sample.propZ,
                    yawDegrees = sample.propYawDeg,
                )
                tm.setTransform(rootInst, m)
            }
        }

        rgbaBuffer.clear()
        val latch = CountDownLatch(1)
        val pbo = Texture.PixelBufferDescriptor(
            rgbaBuffer,
            Texture.Format.RGBA,
            Texture.Type.UBYTE,
            pboHandler,
        ) {
            latch.countDown()
        }

        var began = renderer.beginFrame(swapChain, frameNanos)
        if (!began) {
            renderer.skipFrame()
            began = renderer.beginFrame(swapChain, frameNanos + 16_666_666L)
        }
        if (began) {
            renderer.render(view)
            renderer.readPixels(0, 0, outputWidth, outputHeight, pbo)
            renderer.endFrame()
            engine.flushAndWait()
            latch.await(3, TimeUnit.SECONDS)
        }

        rgbaBuffer.rewind()
        rgbaBuffer.get(rgbaOut)
    }

    /**
     * Converts rendered RGBA bytes into an `ARGB_8888` [Bitmap], un-premultiplying translucent alpha
     * edges cleanly when [transparent] is active to eliminate dark fringe borders.
     */
    fun rgbaToBitmap(rgba: ByteArray, dstBitmap: Bitmap? = null): Bitmap {
        val bmp = dstBitmap ?: Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        bmp.setHasAlpha(true)
        if (transparent) {
            // Convert premultiplied RGBA -> straight RGBA in-place on a copy before writing Bitmap
            var i = 0
            while (i + 3 < rgba.size) {
                val a = rgba[i + 3].toInt() and 0xFF
                if (a in 1..254) {
                    val r = rgba[i].toInt() and 0xFF
                    val g = rgba[i + 1].toInt() and 0xFF
                    val b = rgba[i + 2].toInt() and 0xFF
                    rgba[i] = minOf(255, (r * 255 + (a ushr 1)) / a).toByte()
                    rgba[i + 1] = minOf(255, (g * 255 + (a ushr 1)) / a).toByte()
                    rgba[i + 2] = minOf(255, (b * 255 + (a ushr 1)) / a).toByte()
                }
                i += 4
            }
        } else {
            // Force opaque alpha=255 for clean PNG snapshots
            var i = 3
            while (i < rgba.size) {
                rgba[i] = 0xFF.toByte()
                i += 4
            }
        }
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(rgba))
        return bmp
    }

    override fun close() {
        runCatching {
            engine.flushAndWait()
            shaderLib.restoreOriginalMaterials(palAsset)
            resourceLoader.evictResourceData()
            heldItemAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            fpHandsAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            buddyAvatarAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            gridAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            propAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            permanentStationAssets.forEach { st -> scene.removeEntities(st.entities); assetLoader.destroyAsset(st) }
            permanentStationAssets.clear()
            palAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            envAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            shaderLib.destroy()
            lightRig.destroy()
            resourceLoader.destroy()
            assetLoader.destroy()
            materialProvider.destroyMaterials()
            materialProvider.destroy()
            engine.destroySwapChain(swapChain)
            engine.destroyCameraComponent(cameraEntity)
            engine.entityManager.destroy(cameraEntity)
            engine.destroyView(view)
            engine.destroyScene(scene)
            engine.destroyRenderer(renderer)
            engine.destroy()
        }
        pboThread.quitSafely()
    }
}
