package com.example.pet_gloopie.render

import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.model.RecordedAudioCue
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.RecordedTimeline
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Texture
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Second-pass deterministic offline video renderer for Pet Gloopie.
 *
 * Why two passes solve low live video framerate completely:
 * 1. During live recording (`Pass 1`), the app stays at full 60 FPS and captures only tiny
 *    state keyframes ([RecordedFrameSample]) in RAM (~3 KB/s) with zero GPU readback stalls.
 * 2. When the user hits Stop (`Pass 2`), this renderer creates a headless Filament swapchain
 *    (`Engine.createSwapChain(720, 1280)`), replays every keyframe deterministically at an exact
 *    constant `30 FPS` (`dt = 1/30s`), reads back pixels via `Renderer.readPixels`, converts to
 *    YUV420, and encodes via `MediaCodec` + `MediaMuxer` with exact `presentationTimeUs`.
 */
class OfflineVideoRenderer(
    private val assetCatalog: AssetCatalog,
) {
    companion object {
        private const val VIDEO_WIDTH = 544   // 16-aligned portrait width (clean & fast software YUV)
        private const val VIDEO_HEIGHT = 960  // 16-aligned 9:16 portrait height
        private const val VIDEO_FPS = 30
        private const val BIT_RATE = 4_500_000
    }

    suspend fun renderTimelineToMp4(
        timeline: RecordedTimeline,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Result<Int> {
        val singleThread = Executors.newSingleThreadExecutor { r ->
            Thread(r, "GloopieOfflineRenderThread")
        }.asCoroutineDispatcher()

        return try {
            withContext(singleThread) {
                runCatching {
                    executeOfflineRender(timeline, outputFile, onProgress)
                }
            }
        } finally {
            singleThread.close()
        }
    }

    private fun executeOfflineRender(
        timeline: RecordedTimeline,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Int {
        val samples = timeline.samples
        require(samples.isNotEmpty()) { "Timeline has no recorded frames." }

        val pboThread = HandlerThread("GloopiePboCallback").apply { start() }
        val pboHandler = Handler(pboThread.looper)

        val engine = Engine.create()
        val renderer = engine.createRenderer()
        val scene = engine.createScene()
        val view = engine.createView()
        val cameraEntity = engine.entityManager.create()
        val camera = engine.createCamera(cameraEntity)
        view.scene = scene
        view.camera = camera
        view.viewport = Viewport(0, 0, VIDEO_WIDTH, VIDEO_HEIGHT)
        FilamentLightingHelper.configureMobileView(view)
        val initialFov = samples.firstOrNull()?.cameraFovDeg ?: 42.0
        camera.setProjection(initialFov, VIDEO_WIDTH.toDouble() / VIDEO_HEIGHT, 0.05, 120.0, Camera.Fov.VERTICAL)

        val swapChain = engine.createSwapChain(VIDEO_WIDTH, VIDEO_HEIGHT)
        val materialProvider = UbershaderProvider(engine)
        val assetLoader = AssetLoader(engine, materialProvider, EntityManager.get())
        val resourceLoader = ResourceLoader(engine)
        val lightRig = FilamentLightingHelper.SceneRig(engine, scene)
        val shaderLib = FilamentShaderLibrary(engine)

        val lighting = PetGameEngine.resolveLighting(timeline.timeOfDayMode)
        lightRig.applyProfile(lighting)

        var envAsset: FilamentAsset? = null
        var palAsset: FilamentAsset? = null
        var propAsset: FilamentAsset? = null
        var gridAsset: FilamentAsset? = null
        var fpHandsAsset: FilamentAsset? = null
        var buddyAvatarAsset: FilamentAsset? = null
        var heldItemAsset: FilamentAsset? = null
        var loadedHeldItemPath: String? = null
        val permanentStationAssets = mutableListOf<FilamentAsset>()
        var loadedPropPath: String? = null

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            val tm = engine.transformManager
            // Load environment & permanent world stations only when environment is active (World mode)
            val envPath = timeline.environment?.glbAssetPath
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

            if (timeline.showGrid) {
                runCatching {
                    val buf = assetCatalog.readAssetBytes("placeholders/prop_grid_reference.glb")
                    assetLoader.createAsset(buf)?.let { g ->
                        resourceLoader.loadResources(g)
                        g.releaseSourceData()
                        scene.addEntities(g.entities)
                        gridAsset = g
                        val rInst = tm.getInstance(g.root)
                        if (rInst != 0 && envPath == null) {
                            val m = FloatArray(16)
                            Matrix.setIdentityM(m, 0)
                            Matrix.translateM(m, 0, 0f, -0.36f, 0f)
                            Matrix.scaleM(m, 0, 0.45f, 0.45f, 0.45f)
                            tm.setTransform(rInst, m)
                        }
                    }
                }
            }

            if (samples.any { it.fpHandsMatrix != null }) {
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
            if (samples.any { it.buddyAvatarMatrix != null }) {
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
                ?: throw IllegalStateException("Could not load Pal GLB in offline renderer.")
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

            val totalDurationSec = timeline.durationSec.coerceAtLeast(0.5f)
            val preEncodedAudio = runCatching {
                encodeTimelineAudioToAac(totalDurationSec, timeline.audioCues)
            }.getOrNull()

            // Configure H.264 MediaCodec (flexible YUV420) + MediaMuxer
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            videoCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoCodec.start()
            codec = videoCodec

            val videoMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = videoMuxer
            var trackIndex = -1

            val totalFrames = (totalDurationSec * VIDEO_FPS).toInt().coerceIn(15, VIDEO_FPS * 60)
            val rgbaBuffer = ByteBuffer.allocateDirect(VIDEO_WIDTH * VIDEO_HEIGHT * 4)
            val rgbaArray = ByteArray(VIDEO_WIDTH * VIDEO_HEIGHT * 4)
            val bufferInfo = MediaCodec.BufferInfo()

            for (frameIdx in 0 until totalFrames) {
                val targetTime = frameIdx.toFloat() / VIDEO_FPS
                val sample = sampleNearest(samples, targetTime)

                // Apply exact camera state
                camera.lookAt(
                    sample.cameraEye[0].toDouble(), sample.cameraEye[1].toDouble(), sample.cameraEye[2].toDouble(),
                    sample.cameraCenter[0].toDouble(), sample.cameraCenter[1].toDouble(), sample.cameraCenter[2].toDouble(),
                    sample.cameraUp[0].toDouble(), sample.cameraUp[1].toDouble(), sample.cameraUp[2].toDouble(),
                )

                // Apply exact Pal transform, animation pose, crossfade, morph weights, and eye atlas
                pal.let { pAsset ->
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
                        anim.updateBoneMatrices()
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
                    if (heldPath != null) {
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

                // Swap prop asset only when path changes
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

                // Render single deterministic frame & read pixels off GPU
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

                val frameNanos = 1_000_000_000L + frameIdx * 33_333_333L
                var began = renderer.beginFrame(swapChain, frameNanos)
                if (!began) {
                    renderer.skipFrame()
                    began = renderer.beginFrame(swapChain, frameNanos + 16_666_666L)
                }
                if (began) {
                    renderer.render(view)
                    renderer.readPixels(0, 0, VIDEO_WIDTH, VIDEO_HEIGHT, pbo)
                    renderer.endFrame()
                    engine.flushAndWait()
                    latch.await(2, TimeUnit.SECONDS)
                }

                rgbaBuffer.rewind()
                rgbaBuffer.get(rgbaArray)

                // Queue frame into MediaCodec at exact 30fps presentationTimeUs
                val inIdx = videoCodec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val img = videoCodec.getInputImage(inIdx)
                    if (img != null) {
                        writeRgbaToYuv420(rgbaArray, VIDEO_WIDTH, VIDEO_HEIGHT, img)
                        videoCodec.queueInputBuffer(
                            inIdx,
                            0,
                            img.planes[0].buffer.limit(),
                            frameIdx * (1_000_000L / VIDEO_FPS),
                            0,
                        )
                    } else {
                        videoCodec.queueInputBuffer(inIdx, 0, 0, frameIdx * (1_000_000L / VIDEO_FPS), 0)
                    }
                }

                val drained = drainEncoder(videoCodec, videoMuxer, bufferInfo, trackIndex, muxerStarted, endOfStream = false, preEncodedAudio = preEncodedAudio)
                trackIndex = drained.first
                muxerStarted = drained.second
                onProgress(((frameIdx + 1).toFloat() / totalFrames).coerceIn(0f, 1f))
            }

            // Signal End-Of-Stream
            val eosIdx = videoCodec.dequeueInputBuffer(10_000L)
            if (eosIdx >= 0) {
                videoCodec.queueInputBuffer(
                    eosIdx,
                    0,
                    0,
                    totalFrames * (1_000_000L / VIDEO_FPS),
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
            }
            val finalDrain = drainEncoder(videoCodec, videoMuxer, bufferInfo, trackIndex, muxerStarted, endOfStream = true, preEncodedAudio = preEncodedAudio)
            muxerStarted = finalDrain.second

            android.util.Log.d("OfflineVideoRenderer", "Encoding $totalFrames frames cleanly, muxerStarted=$muxerStarted")
            return ((totalFrames + VIDEO_FPS / 2) / VIDEO_FPS).coerceAtLeast(1)
        } finally {
            android.util.Log.d(
                "OfflineVideoRenderer",
                "Cleanup start: prop=${propAsset != null} pal=${palAsset != null} env=${envAsset != null} muxerStarted=$muxerStarted",
            )
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }

            engine.flushAndWait()
            shaderLib.restoreOriginalMaterials(palAsset)
            runCatching { resourceLoader.evictResourceData() }
            heldItemAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            fpHandsAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            buddyAvatarAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            gridAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            propAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            permanentStationAssets.forEach { st -> scene.removeEntities(st.entities); assetLoader.destroyAsset(st) }
            permanentStationAssets.clear()
            palAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            envAsset?.let { scene.removeEntities(it.entities); assetLoader.destroyAsset(it) }
            android.util.Log.d("OfflineVideoRenderer", "Assets destroyed, destroying assetLoader & materials")
            shaderLib.destroy()
            lightRig.destroy()
            assetLoader.destroy()
            materialProvider.destroyMaterials()
            materialProvider.destroy()
            resourceLoader.destroy()
            engine.destroySwapChain(swapChain)
            engine.destroyCameraComponent(cameraEntity)
            engine.entityManager.destroy(cameraEntity)
            engine.destroyView(view)
            engine.destroyScene(scene)
            engine.destroyRenderer(renderer)
            engine.destroy()
            pboThread.quitSafely()
            android.util.Log.d("OfflineVideoRenderer", "Cleanup complete")
        }
    }

    private fun sampleNearest(samples: List<RecordedFrameSample>, t: Float): RecordedFrameSample {
        var lo = 0
        var hi = samples.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (samples[mid].timeSec < t) lo = mid + 1 else hi = mid
        }
        if (lo > 0 && abs(samples[lo - 1].timeSec - t) < abs(samples[lo].timeSec - t)) {
            return samples[lo - 1]
        }
        return samples[lo]
    }

    private class PreEncodedAudio(
        val format: MediaFormat,
        val packets: List<Pair<ByteArray, MediaCodec.BufferInfo>>,
    )

    private fun encodeTimelineAudioToAac(
        durationSec: Float,
        cues: List<RecordedAudioCue>,
    ): PreEncodedAudio? {
        val pcmBytes = WavAudioMixer.mixCuesToPcm16Le(durationSec, cues) { path ->
            runCatching {
                val buf = assetCatalog.readAssetBytes(path)
                ByteArray(buf.remaining()).also { buf.get(it) }
            }.getOrNull()
        }
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            WavAudioMixer.TARGET_SAMPLE_RATE,
            1,
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val aac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        aac.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        aac.start()

        val packets = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var outputFormat: MediaFormat? = null
        val outInfo = MediaCodec.BufferInfo()
        val chunkBytes = 2048 // 1024 samples @ 16-bit mono
        var offset = 0
        var eosSent = false
        var totalSamplesFed = 0L

        try {
            while (true) {
                if (!eosSent) {
                    val inIdx = aac.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = aac.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (offset < pcmBytes.size) {
                                val count = minOf(chunkBytes, pcmBytes.size - offset, inBuf.remaining())
                                inBuf.put(pcmBytes, offset, count)
                                val ptsUs = (totalSamplesFed * 1_000_000L) / WavAudioMixer.TARGET_SAMPLE_RATE
                                offset += count
                                totalSamplesFed += (count / 2)
                                aac.queueInputBuffer(inIdx, 0, count, ptsUs, 0)
                            } else {
                                val ptsUs = (totalSamplesFed * 1_000_000L) / WavAudioMixer.TARGET_SAMPLE_RATE
                                aac.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                eosSent = true
                            }
                        }
                    }
                }

                val outIdx = aac.dequeueOutputBuffer(outInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = aac.outputFormat
                    }
                    outIdx >= 0 -> {
                        val outBuf = aac.getOutputBuffer(outIdx)
                        if (outBuf != null && outInfo.size > 0 &&
                            (outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(outInfo.offset)
                            outBuf.limit(outInfo.offset + outInfo.size)
                            val copy = ByteArray(outInfo.size)
                            outBuf.get(copy)
                            val cloneInfo = MediaCodec.BufferInfo().apply {
                                set(0, copy.size, outInfo.presentationTimeUs, outInfo.flags)
                            }
                            packets.add(copy to cloneInfo)
                        }
                        aac.releaseOutputBuffer(outIdx, false)
                        if ((outInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        } finally {
            runCatching { aac.stop() }
            runCatching { aac.release() }
        }
        val finalFmt = outputFormat ?: return null
        return PreEncodedAudio(finalFmt, packets)
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        initialTrack: Int,
        initialStarted: Boolean,
        endOfStream: Boolean,
        preEncodedAudio: PreEncodedAudio?,
    ): Pair<Int, Boolean> {
        var trackIdx = initialTrack
        var started = initialStarted
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIdx = muxer.addTrack(codec.outputFormat)
                    val audioTrackIdx = if (preEncodedAudio != null) {
                        muxer.addTrack(preEncodedAudio.format)
                    } else {
                        -1
                    }
                    muxer.start()
                    started = true
                    if (audioTrackIdx >= 0 && preEncodedAudio != null) {
                        for ((bytes, aInfo) in preEncodedAudio.packets) {
                            muxer.writeSampleData(audioTrackIdx, ByteBuffer.wrap(bytes), aInfo)
                        }
                    }
                }
                outIdx >= 0 -> {
                    val encoded = codec.getOutputBuffer(outIdx)
                    if (encoded != null && info.size > 0 && started && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        encoded.position(info.offset)
                        encoded.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIdx, encoded, info)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
        return trackIdx to started
    }

    /**
     * Converts Filament `readPixels` RGBA buffer directly (already top-down on Android) into
     * planar/semi-planar YUV420 directly inside a `MediaCodec` input `Image`.
     */
    private fun writeRgbaToYuv420(
        rgba: ByteArray,
        width: Int,
        height: Int,
        image: android.media.Image,
    ) {
        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer
        val yRowStride = planes[0].rowStride
        val uvRowStride = planes[1].rowStride
        val uvPixelStride = planes[1].pixelStride

        yBuf.clear()
        uBuf.clear()
        vBuf.clear()

        for (y in 0 until height) {
            val srcRow = y * width * 4
            val yRowOffset = y * yRowStride
            val uvRowOffset = (y shr 1) * uvRowStride

            for (x in 0 until width) {
                val p = srcRow + x * 4
                val r = rgba[p].toInt() and 0xFF
                val g = rgba[p + 1].toInt() and 0xFF
                val b = rgba[p + 2].toInt() and 0xFF

                val luma = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yBuf.put(yRowOffset + x, luma.toByte())

                if ((y and 1) == 0 && (x and 1) == 0) {
                    val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val uvIndex = uvRowOffset + (x shr 1) * uvPixelStride
                    uBuf.put(uvIndex, u.toByte())
                    vBuf.put(uvIndex, v.toByte())
                }
            }
        }
    }
}

/**
 * Pure-Kotlin RIFF `.wav` PCM-16 parser, linear resampler, and timeline SFX mixer targeting
 * 48 kHz mono 16-bit PCM so recorded Pet World MP4 clips include synced sound effects.
 */
internal object WavAudioMixer {
    const val TARGET_SAMPLE_RATE = 48_000

    fun parseWavToMono48kFloats(wavBytes: ByteArray): FloatArray? {
        if (wavBytes.size < 44) return null
        val bb = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = ByteArray(4).also { bb.get(it) }.decodeToString()
        bb.int // chunk size
        val wave = ByteArray(4).also { bb.get(it) }.decodeToString()
        if (riff != "RIFF" || wave != "WAVE") return null

        var audioFormat = 1
        var channels = 1
        var sampleRate = TARGET_SAMPLE_RATE
        var bitsPerSample = 16
        var pcmOffset = -1
        var pcmByteCount = 0

        while (bb.remaining() >= 8) {
            val idBytes = ByteArray(4).also { bb.get(it) }
            val chunkId = idBytes.decodeToString()
            val chunkSize = bb.int.coerceAtLeast(0)
            if (chunkId == "fmt " && chunkSize >= 16 && bb.remaining() >= 16) {
                audioFormat = bb.short.toInt() and 0xFFFF
                channels = (bb.short.toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = bb.int.coerceAtLeast(8_000)
                bb.int // byteRate
                bb.short // blockAlign
                bitsPerSample = bb.short.toInt() and 0xFFFF
                val extra = chunkSize - 16
                if (extra > 0 && bb.remaining() >= extra) bb.position(bb.position() + extra)
            } else if (chunkId == "data") {
                pcmOffset = bb.position()
                pcmByteCount = minOf(chunkSize, bb.remaining())
                break
            } else {
                val skip = chunkSize + (chunkSize and 1)
                if (skip > bb.remaining()) break
                bb.position(bb.position() + skip)
            }
        }

        if (audioFormat != 1 || bitsPerSample != 16 || pcmOffset < 0 || pcmByteCount < 2 * channels) {
            return null
        }

        val frameSize = 2 * channels
        val frameCount = pcmByteCount / frameSize
        val mono = FloatArray(frameCount)
        bb.position(pcmOffset)
        for (i in 0 until frameCount) {
            var acc = 0f
            for (c in 0 until channels) {
                acc += bb.short / 32768f
            }
            mono[i] = acc / channels
        }

        if (sampleRate == TARGET_SAMPLE_RATE || frameCount < 2) return mono
        val ratio = sampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val outLen = ((frameCount.toDouble() * TARGET_SAMPLE_RATE) / sampleRate).toInt().coerceAtLeast(1)
        return FloatArray(outLen) { idx ->
            val srcPos = idx * ratio
            val i0 = srcPos.toInt().coerceIn(0, frameCount - 1)
            val i1 = (i0 + 1).coerceIn(0, frameCount - 1)
            val frac = (srcPos - i0).toFloat()
            mono[i0] * (1f - frac) + mono[i1] * frac
        }
    }

    fun mixCuesToPcm16Le(
        durationSec: Float,
        cues: List<RecordedAudioCue>,
        loadBytes: (String) -> ByteArray?,
    ): ByteArray {
        val totalSamples = (durationSec.coerceAtLeast(0.5f) * TARGET_SAMPLE_RATE).toInt().coerceAtLeast(24_000)
        val mix = FloatArray(totalSamples)
        val decodedCache = mutableMapOf<String, FloatArray?>()

        for (cue in cues) {
            val clip = decodedCache.getOrPut(cue.assetPath) {
                loadBytes(cue.assetPath)?.let { parseWavToMono48kFloats(it) }
            } ?: continue
            val startIdx = (cue.timeSec * TARGET_SAMPLE_RATE).roundToInt().coerceIn(0, totalSamples - 1)
            val endIdx = minOf(totalSamples, startIdx + clip.size)
            for (i in startIdx until endIdx) {
                mix[i] += clip[i - startIdx] * 0.85f
            }
        }

        val out = ByteArray(totalSamples * 2)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (s in mix) {
            val soft = tanh(s.toDouble()).toFloat()
            val pcm = (soft * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            bb.putShort(pcm)
        }
        return out
    }
}
