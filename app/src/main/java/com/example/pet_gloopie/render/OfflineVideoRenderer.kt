package com.example.pet_gloopie.render

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.capture.AnimatedWebpEncoder
import com.example.pet_gloopie.model.CaptureResolutionPreset
import com.example.pet_gloopie.model.RecordedAudioCue
import com.example.pet_gloopie.model.RecordedFrameSample
import com.example.pet_gloopie.model.RecordedTimeline
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Deterministic headless Filament capture engine backing:
 * 1. High-resolution offscreen PNG snapshots (`720p..4K`, opaque or RGBA alpha-transparent)
 * 2. Constant `30 FPS` H.264 + AAC MP4 recordings at configurable framing & resolution
 * 3. `20 FPS` RGBA Alpha-Transparent Animated WebP exports when `transparentBackground` is enabled.
 */
class OfflineVideoRenderer(
    private val assetCatalog: AssetCatalog,
) {
    companion object {
        private const val VIDEO_FPS = 30
        private const val WEBP_FPS = 20
        private const val MAX_WEBP_FRAMES = 240
    }

    suspend fun renderSnapshotBitmap(timeline: RecordedTimeline): Result<Bitmap> {
        val singleThread = Executors.newSingleThreadExecutor { r ->
            Thread(r, "GloopieOfflinePhotoThread")
        }.asCoroutineDispatcher()
        return try {
            withContext(singleThread) {
                runCatching {
                    val sample = timeline.samples.firstOrNull()
                        ?: throw IllegalStateException("Snapshot timeline has no sample.")
                    val cropAspect = (
                        timeline.viewportWidthPx.toFloat() * timeline.cropRect.widthFrac
                        ) / (timeline.viewportHeightPx.coerceAtLeast(1).toFloat() * timeline.cropRect.heightFrac)
                    val (w, h) = FilamentLightingHelper.computeCaptureDimensions(
                        aspectRatio = cropAspect,
                        preset = timeline.captureSettings.resolutionPreset,
                        maxEdgeCapPx = 4096,
                    )
                    HeadlessFilamentCaptureSession(assetCatalog, timeline, w, h).use { session ->
                        val rgba = ByteArray(w * h * 4)
                        session.renderSampleToRgba(sample, 1_000_000_000L, rgba)
                        session.rgbaToBitmap(rgba)
                    }
                }
            }
        } finally {
            singleThread.close()
        }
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
                    executeOfflineMp4Render(timeline, outputFile, onProgress)
                }
            }
        } finally {
            singleThread.close()
        }
    }

    suspend fun renderTimelineToAnimatedWebp(
        timeline: RecordedTimeline,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Result<Int> {
        val singleThread = Executors.newSingleThreadExecutor { r ->
            Thread(r, "GloopieOfflineWebpThread")
        }.asCoroutineDispatcher()

        return try {
            withContext(singleThread) {
                runCatching {
                    executeOfflineWebpRender(timeline, outputFile, onProgress)
                }
            }
        } finally {
            singleThread.close()
        }
    }

    private fun resolveSafeAvcDimensions(
        cropAspect: Float,
        preset: CaptureResolutionPreset,
    ): Pair<Int, Int> {
        val (desiredW, desiredH) = FilamentLightingHelper.computeCaptureDimensions(
            aspectRatio = cropAspect,
            preset = preset,
            maxEdgeCapPx = 3840,
        )
        val caps = runCatching {
            val codecInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
            }
            codecInfo?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)?.videoCapabilities
        }.getOrNull() ?: return desiredW to desiredH

        if (caps.isSizeSupported(desiredW, desiredH)) return desiredW to desiredH
        for (scale in listOf(0.85f, 0.75f, 0.6f, 0.5f)) {
            val w = (((desiredW * scale).roundToInt() + 8) and 0xFFFFFFF0.toInt()).coerceAtLeast(320)
            val h = (((desiredH * scale).roundToInt() + 8) and 0xFFFFFFF0.toInt()).coerceAtLeast(320)
            if (caps.isSizeSupported(w, h)) return w to h
        }
        return 720 to 1280
    }

    private fun executeOfflineMp4Render(
        timeline: RecordedTimeline,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Int {
        val samples = timeline.samples
        require(samples.isNotEmpty()) { "Timeline has no recorded frames." }

        val cropAspect = (
            timeline.viewportWidthPx.toFloat() * timeline.cropRect.widthFrac
            ) / (timeline.viewportHeightPx.coerceAtLeast(1).toFloat() * timeline.cropRect.heightFrac)
        val (videoWidth, videoHeight) = resolveSafeAvcDimensions(cropAspect, timeline.captureSettings.resolutionPreset)
        val bitRate = (videoWidth.toLong() * videoHeight.toLong() * 6L).coerceIn(4_500_000L, 24_000_000L).toInt()

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        HeadlessFilamentCaptureSession(assetCatalog, timeline, videoWidth, videoHeight).use { session ->
            try {
                val totalDurationSec = timeline.durationSec.coerceAtLeast(0.5f)
                val preEncodedAudio = runCatching {
                    encodeTimelineAudioToAac(totalDurationSec, timeline.audioCues)
                }.getOrNull()

                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, videoWidth, videoHeight).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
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
                val rgbaArray = ByteArray(videoWidth * videoHeight * 4)
                val bufferInfo = MediaCodec.BufferInfo()

                for (frameIdx in 0 until totalFrames) {
                    val targetTime = frameIdx.toFloat() / VIDEO_FPS
                    val sample = sampleNearest(samples, targetTime)
                    val frameNanos = 1_000_000_000L + frameIdx * 33_333_333L
                    session.renderSampleToRgba(sample, frameNanos, rgbaArray)

                    val inIdx = videoCodec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val img = videoCodec.getInputImage(inIdx)
                        if (img != null) {
                            writeRgbaToYuv420(rgbaArray, videoWidth, videoHeight, img)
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

                    val drained = drainEncoder(
                        codec = videoCodec,
                        muxer = videoMuxer,
                        info = bufferInfo,
                        initialTrack = trackIndex,
                        initialStarted = muxerStarted,
                        endOfStream = false,
                        preEncodedAudio = preEncodedAudio,
                    )
                    trackIndex = drained.first
                    muxerStarted = drained.second
                    onProgress(((frameIdx + 1).toFloat() / totalFrames).coerceIn(0f, 1f))
                }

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
                val finalDrain = drainEncoder(
                    codec = videoCodec,
                    muxer = videoMuxer,
                    info = bufferInfo,
                    initialTrack = trackIndex,
                    initialStarted = muxerStarted,
                    endOfStream = true,
                    preEncodedAudio = preEncodedAudio,
                )
                muxerStarted = finalDrain.second

                android.util.Log.d(
                    "OfflineVideoRenderer",
                    "MP4 encoded ${videoWidth}x${videoHeight} frames=$totalFrames muxerStarted=$muxerStarted",
                )
                return ((totalFrames + VIDEO_FPS / 2) / VIDEO_FPS).coerceAtLeast(1)
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { if (muxerStarted) muxer?.stop() }
                runCatching { muxer?.release() }
            }
        }
    }

    private fun executeOfflineWebpRender(
        timeline: RecordedTimeline,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Int {
        val samples = timeline.samples
        require(samples.isNotEmpty()) { "Timeline has no recorded frames." }

        val cropAspect = (
            timeline.viewportWidthPx.toFloat() * timeline.cropRect.widthFrac
            ) / (timeline.viewportHeightPx.coerceAtLeast(1).toFloat() * timeline.cropRect.heightFrac)
        val cappedPreset = when (timeline.captureSettings.resolutionPreset) {
            CaptureResolutionPreset.UHD_2160, CaptureResolutionPreset.QHD_1440 -> CaptureResolutionPreset.FHD_1080
            else -> timeline.captureSettings.resolutionPreset
        }
        val (webpWidth, webpHeight) = FilamentLightingHelper.computeCaptureDimensions(
            aspectRatio = cropAspect,
            preset = cappedPreset,
            maxEdgeCapPx = 1920,
        )

        val totalDurationSec = timeline.durationSec.coerceIn(0.5f, 12.0f)
        val totalFrames = (totalDurationSec * WEBP_FPS).toInt().coerceIn(8, MAX_WEBP_FRAMES)
        val frameDurationMs = 1000 / WEBP_FPS
        val rgbaArray = ByteArray(webpWidth * webpHeight * 4)
        val encodedFrames = ArrayList<Pair<ByteArray, Int>>(totalFrames)
        val reusableBitmap = Bitmap.createBitmap(webpWidth, webpHeight, Bitmap.Config.ARGB_8888)

        HeadlessFilamentCaptureSession(assetCatalog, timeline, webpWidth, webpHeight).use { session ->
            try {
                for (frameIdx in 0 until totalFrames) {
                    val targetTime = frameIdx.toFloat() / WEBP_FPS
                    val sample = sampleNearest(samples, targetTime)
                    val frameNanos = 1_000_000_000L + frameIdx * 50_000_000L
                    session.renderSampleToRgba(sample, frameNanos, rgbaArray)
                    session.rgbaToBitmap(rgbaArray, dstBitmap = reusableBitmap)
                    val webpBytes = AnimatedWebpEncoder.compressBitmapToSingleWebp(reusableBitmap, quality = 88)
                    encodedFrames.add(webpBytes to frameDurationMs)
                    onProgress(((frameIdx + 1).toFloat() / totalFrames).coerceIn(0f, 1f))
                }
            } finally {
                reusableBitmap.recycle()
            }
        }

        FileOutputStream(outputFile).use { fos ->
            AnimatedWebpEncoder.writeAnimatedWebpFromFrameBytes(
                width = webpWidth,
                height = webpHeight,
                singleFrameWebpPayloads = encodedFrames,
                output = fos,
                loopCount = 0,
            )
        }
        android.util.Log.d(
            "OfflineVideoRenderer",
            "Animated WebP encoded ${webpWidth}x${webpHeight} frames=${encodedFrames.size}",
        )
        return ((totalFrames + WEBP_FPS / 2) / WEBP_FPS).coerceAtLeast(1)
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
        val yPixelStride = planes[0].pixelStride
        val uvRowStride = planes[1].rowStride
        val uvPixelStride = planes[1].pixelStride

        yBuf.clear()
        uBuf.clear()
        vBuf.clear()

        val yRow = ByteArray(width)
        val uvHalfW = width shr 1
        val uRow = ByteArray(uvHalfW)
        val vRow = ByteArray(uvHalfW)

        for (y in 0 until height) {
            val srcRow = y * width * 4
            val yRowOffset = y * yRowStride
            val evenRow = (y and 1) == 0

            for (x in 0 until width) {
                val p = srcRow + x * 4
                val r = rgba[p].toInt() and 0xFF
                val g = rgba[p + 1].toInt() and 0xFF
                val b = rgba[p + 2].toInt() and 0xFF

                val luma = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yRow[x] = luma.toByte()

                if (evenRow && (x and 1) == 0) {
                    val hx = x shr 1
                    uRow[hx] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                    vRow[hx] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                }
            }

            if (yPixelStride == 1) {
                yBuf.position(yRowOffset)
                yBuf.put(yRow)
            } else {
                for (x in 0 until width) yBuf.put(yRowOffset + x * yPixelStride, yRow[x])
            }

            if (evenRow) {
                val uvRowOffset = (y shr 1) * uvRowStride
                if (uvPixelStride == 1) {
                    uBuf.position(uvRowOffset)
                    uBuf.put(uRow)
                    vBuf.position(uvRowOffset)
                    vBuf.put(vRow)
                } else {
                    for (hx in 0 until uvHalfW) {
                        val uvIdx = uvRowOffset + hx * uvPixelStride
                        uBuf.put(uvIdx, uRow[hx])
                        vBuf.put(uvIdx, vRow[hx])
                    }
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
