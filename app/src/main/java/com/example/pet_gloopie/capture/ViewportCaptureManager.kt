package com.example.pet_gloopie.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.model.CapturedSnapshot
import com.example.pet_gloopie.model.RecordedClip
import com.example.pet_gloopie.model.RecordedTimeline
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.render.OfflineVideoRenderer
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Video/Photo capture pipeline capabilities exposed in the Capture sheet.
 */
enum class RecordingPipelineOption(
    val title: String,
    val description: String,
) {
    PIXEL_COPY_SNAPSHOT(
        title = "3D Snapshot (Active Now)",
        description = "Uses Android PixelCopy on Filament's SurfaceView to capture crisp ARGB PNGs.",
    ),
    MEDIA_RECORDER_SURFACE(
        title = "Two-Pass HD Offline Recorder (Active Now)",
        description = "Captures zero-lag 60Hz scene keyframes live, then renders deterministic 30 FPS H.264 MP4 offscreen into Movies/GloopiePet.",
    ),
    MEDIA_PROJECTION_SCREEN(
        title = "Full Portrait Screen + HUD (Future)",
        description = "Android MediaProjection capture recording both the 3D scene and Compose pet overlay.",
    ),
}

/**
 * Handles capturing still frames from Android [SurfaceView] instances used by Filament & SceneView.
 *
 * Why `PixelCopy` is necessary:
 * Standard Android `View.draw(canvas)` cannot capture a `SurfaceView` because OpenGL/Vulkan
 * renders directly to a dedicated hardware compositor layer behind the app window.
 * `PixelCopy.request(surfaceView, ...)` (available since API 24; our `minSdk` is 26) asks
 * SurfaceFlinger/hardware composer to copy the live 3D surface safely into a [Bitmap].
 */
class ViewportCaptureManager(private val context: Context) {

    private val capturesDir: File = File(context.filesDir, "captures").apply {
        mkdirs()
    }

    private val recordingsDir: File = File(context.filesDir, "recordings").apply {
        mkdirs()
    }

    private class ActiveRecordingSession(
        val mediaRecorder: MediaRecorder,
        val recorderSurface: Surface,
        val outputFile: File,
        val palName: String,
        val prototypeMode: RendererPrototypeMode,
        val handlerThread: HandlerThread,
        val handler: Handler,
        val frameBitmap: Bitmap,
        val startTimeMs: Long,
        val isStopping: AtomicBoolean = AtomicBoolean(false),
        val copyInFlight: AtomicBoolean = AtomicBoolean(false),
        val framesWritten: AtomicInteger = AtomicInteger(0),
        var lastReportedSec: Int = -1,
    )

    @Volatile
    private var activeRecording: ActiveRecordingSession? = null

    fun isRecording(): Boolean = activeRecording != null

    /**
     * Lists saved snapshots inside app-private storage, newest first.
     */
    fun loadSavedSnapshots(): List<CapturedSnapshot> {
        return capturesDir
            .listFiles { file -> file.isFile && file.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                CapturedSnapshot(
                    id = file.nameWithoutExtension,
                    filePath = file.absolutePath,
                    fileName = file.name,
                    timestampEpochMs = file.lastModified(),
                    palName = file.nameWithoutExtension.substringBefore("_").ifBlank { "Gloopie" },
                    prototypeMode = RendererPrototypeMode.PET_WORLD,
                )
            }
            ?: emptyList()
    }

    /**
     * Lists saved clips (H.264 MP4 and Transparent Animated WebP) inside app-private storage, newest first.
     */
    fun loadSavedRecordings(): List<RecordedClip> {
        return recordingsDir
            .listFiles { file ->
                file.isFile &&
                    (file.extension.equals("mp4", ignoreCase = true) || file.extension.equals("webp", ignoreCase = true)) &&
                    file.length() > 1024L
            }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val isWebp = file.extension.equals("webp", ignoreCase = true)
                RecordedClip(
                    id = file.nameWithoutExtension,
                    filePath = file.absolutePath,
                    fileName = file.name,
                    durationSec = if (isWebp) 2 else readDurationSec(file),
                    timestampEpochMs = file.lastModified(),
                    palName = file.nameWithoutExtension.substringBefore("_").ifBlank { "Gloopie" },
                    prototypeMode = RendererPrototypeMode.PET_WORLD,
                    isTransparentWebp = isWebp,
                )
            }
            ?: emptyList()
    }

    private fun readDurationSec(file: File): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ((ms + 500L) / 1000L).toInt().coerceAtLeast(1)
        } catch (_: Throwable) {
            1
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * Captures the live 3D [SurfaceView], saves a PNG to app storage, and optionally exports
     * a copy into the public `Pictures/GloopiePet` MediaStore folder on Android 10+ (API 29+).
     */
    fun captureSurfaceSnapshot(
        surfaceView: SurfaceView,
        palName: String,
        prototypeMode: RendererPrototypeMode,
        exportToGallery: Boolean = true,
        onResult: (Result<CapturedSnapshot>) -> Unit,
    ) {
        val width = surfaceView.width
        val height = surfaceView.height
        if (width <= 0 || height <= 0 || !surfaceView.holder.surface.isValid) {
            onResult(Result.failure(IllegalStateException("3D surface is not ready for capture yet.")))
            return
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val mainHandler = Handler(Looper.getMainLooper())

        try {
            PixelCopy.request(
                surfaceView,
                bitmap,
                { copyResult ->
                    if (copyResult == PixelCopy.SUCCESS) {
                        val saved = persistBitmap(bitmap, palName, prototypeMode, exportToGallery)
                        bitmap.recycle()
                        onResult(saved)
                    } else {
                        bitmap.recycle()
                        onResult(
                            Result.failure(
                                IllegalStateException("PixelCopy failed with status code $copyResult")
                            )
                        )
                    }
                },
                mainHandler,
            )
        } catch (t: Throwable) {
            bitmap.recycle()
            onResult(Result.failure(t))
        }
    }

    private fun persistBitmap(
        bitmap: Bitmap,
        palName: String,
        prototypeMode: RendererPrototypeMode,
        exportToGallery: Boolean,
    ): Result<CapturedSnapshot> = runCatching {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val safePal = palName.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "${safePal}_$stamp.png"
        val outFile = File(capturesDir, fileName)

        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }

        if (exportToGallery && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportPngToMediaStore(bitmap, fileName)
        }

        CapturedSnapshot(
            id = UUID.randomUUID().toString(),
            filePath = outFile.absolutePath,
            fileName = fileName,
            timestampEpochMs = now,
            palName = palName,
            prototypeMode = prototypeMode,
        )
    }

    private fun exportPngToMediaStore(bitmap: Bitmap, fileName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GloopiePet")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
        runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }.onFailure {
            resolver.delete(uri, null, null)
        }
    }

    fun deleteSnapshot(snapshot: CapturedSnapshot): Boolean {
        return File(snapshot.filePath).delete()
    }

    /**
     * Starts HUD-free portrait H.264 MP4 recording of [surfaceView].
     *
     * Architecture note (important for Filament stability):
     * Passing `MediaRecorder.getSurface()` directly as a Filament `SwapChain` target can trip
     * hardware encoder `EGL_TIMESTAMPS_ANDROID` / `getFrameTimestamps` failures on Snapdragon devices.
     * Instead, we pump frames with `PixelCopy.request(surfaceView, ...)` on a dedicated worker thread
     * and blit onto `recorderSurface.lockHardwareCanvas()`, making recording uniform across all 3
     * prototypes (`Pet World`, `Filament Studio`, and `SceneView`) with zero permission prompts.
     */
    fun startSurfaceRecording(
        surfaceView: SurfaceView,
        palName: String,
        prototypeMode: RendererPrototypeMode,
        onElapsedSeconds: (Int) -> Unit,
        onError: (Throwable) -> Unit,
    ): Result<Unit> = runCatching {
        if (activeRecording != null) {
            throw IllegalStateException("Recording is already in progress.")
        }
        val svWidth = surfaceView.width
        val svHeight = surfaceView.height
        if (svWidth <= 0 || svHeight <= 0 || !surfaceView.holder.surface.isValid) {
            throw IllegalStateException("3D surface is not ready for video recording.")
        }

        val targetWidth = 720
        val rawHeight = (targetWidth.toFloat() * svHeight / svWidth).toInt()
        val targetHeight = (rawHeight and 0xFFFFFFF0.toInt()).coerceIn(640, 1440)

        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val safePal = palName.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val outFile = File(recordingsDir, "${safePal}_$stamp.mp4")

        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        recorder.setVideoSize(targetWidth, targetHeight)
        recorder.setVideoFrameRate(24)
        recorder.setVideoEncodingBitRate(6_000_000)
        recorder.setOutputFile(outFile.absolutePath)
        recorder.prepare()

        val recorderSurface = recorder.surface
        recorder.start()

        val thread = HandlerThread("GloopieVideoRecorder").apply { start() }
        val workerHandler = Handler(thread.looper)
        val mainHandler = Handler(Looper.getMainLooper())
        val frameBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)

        val session = ActiveRecordingSession(
            mediaRecorder = recorder,
            recorderSurface = recorderSurface,
            outputFile = outFile,
            palName = palName,
            prototypeMode = prototypeMode,
            handlerThread = thread,
            handler = workerHandler,
            frameBitmap = frameBitmap,
            startTimeMs = now,
        )
        activeRecording = session

        val pumpRunnable = object : Runnable {
            override fun run() {
                if (session.isStopping.get() || activeRecording !== session) return
                workerHandler.postDelayed(this, 42L)

                if (!surfaceView.isAttachedToWindow || !surfaceView.holder.surface.isValid) {
                    return
                }
                if (!session.copyInFlight.compareAndSet(false, true)) {
                    return
                }

                try {
                    PixelCopy.request(
                        surfaceView,
                        session.frameBitmap,
                        { copyResult ->
                            try {
                                if (!session.isStopping.get() && copyResult == PixelCopy.SUCCESS) {
                                    val canvas = session.recorderSurface.lockHardwareCanvas()
                                    try {
                                        canvas.drawBitmap(session.frameBitmap, 0f, 0f, null)
                                        session.framesWritten.incrementAndGet()
                                    } finally {
                                        session.recorderSurface.unlockCanvasAndPost(canvas)
                                    }
                                    val sec = ((System.currentTimeMillis() - session.startTimeMs) / 1000L)
                                        .toInt()
                                        .coerceAtLeast(0)
                                    if (sec != session.lastReportedSec) {
                                        session.lastReportedSec = sec
                                        mainHandler.post { onElapsedSeconds(sec) }
                                    }
                                }
                            } catch (t: Throwable) {
                                if (!session.isStopping.get()) {
                                    mainHandler.post { onError(t) }
                                }
                            } finally {
                                session.copyInFlight.set(false)
                            }
                        },
                        workerHandler,
                    )
                } catch (t: Throwable) {
                    session.copyInFlight.set(false)
                    if (!session.isStopping.get()) {
                        mainHandler.post { onError(t) }
                    }
                }
            }
        }
        workerHandler.post(pumpRunnable)
    }

    /**
     * Stops active recording (must be called off main UI thread if waiting for in-flight frame),
     * finalizes the MP4 file, and exports a copy to `Movies/GloopiePet` on Android 10+.
     */
    fun stopSurfaceRecording(exportToGallery: Boolean = true): Result<RecordedClip> = runCatching {
        val session = activeRecording
            ?: throw IllegalStateException("No active video recording to stop.")
        activeRecording = null
        session.isStopping.set(true)

        // Wait briefly for any in-flight PixelCopy frame blit to release lockHardwareCanvas
        var waitMs = 0
        while (session.copyInFlight.get() && waitMs < 250) {
            Thread.sleep(10L)
            waitMs += 10
        }

        // Ensure at least one frame was pushed so MediaRecorder.stop() doesn't throw on ultra-short clips
        if (session.framesWritten.get() == 0) {
            runCatching {
                val canvas = session.recorderSurface.lockHardwareCanvas()
                try {
                    canvas.drawBitmap(session.frameBitmap, 0f, 0f, null)
                } finally {
                    session.recorderSurface.unlockCanvasAndPost(canvas)
                }
            }
        }

        var stopError: Throwable? = null
        try {
            session.mediaRecorder.stop()
        } catch (t: Throwable) {
            stopError = t
        } finally {
            runCatching { session.mediaRecorder.reset() }
            runCatching { session.mediaRecorder.release() }
            runCatching { session.recorderSurface.release() }
            runCatching { session.handlerThread.quitSafely() }
            runCatching { session.frameBitmap.recycle() }
        }

        if (stopError != null || !session.outputFile.exists() || session.outputFile.length() <= 1024L) {
            runCatching { session.outputFile.delete() }
            throw stopError ?: IllegalStateException("Recording was too short to save.")
        }

        if (exportToGallery && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportFileToMediaStore(session.outputFile, "video/mp4", "${Environment.DIRECTORY_MOVIES}/GloopiePet")
        }

        val elapsedSec = ((System.currentTimeMillis() - session.startTimeMs + 500L) / 1000L)
            .toInt()
            .coerceAtLeast(1)

        RecordedClip(
            id = UUID.randomUUID().toString(),
            filePath = session.outputFile.absolutePath,
            fileName = session.outputFile.name,
            durationSec = elapsedSec,
            timestampEpochMs = session.outputFile.lastModified(),
            palName = session.palName,
            prototypeMode = session.prototypeMode,
        )
    }

    fun cancelRecordingSilently() {
        val session = activeRecording ?: return
        activeRecording = null
        session.isStopping.set(true)
        runCatching { session.mediaRecorder.stop() }
        runCatching { session.mediaRecorder.release() }
        runCatching { session.recorderSurface.release() }
        runCatching { session.handlerThread.quitSafely() }
        runCatching { session.frameBitmap.recycle() }
        runCatching { session.outputFile.delete() }
    }

    private fun exportFileToMediaStore(file: File, mimeType: String, relativeDir: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val isImage = mimeType.startsWith("image/")
        val collection = if (isImage) {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: return
        runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }.onFailure {
            resolver.delete(uri, null, null)
        }
    }

    fun deleteRecording(clip: RecordedClip): Boolean {
        return File(clip.filePath).delete()
    }

    /**
     * Renders a single high-resolution (`720p..4K`, opaque or RGBA alpha-transparent) snapshot PNG
     * cleanly offscreen with exact framing-rect sub-frustum projection, MSAA, and SSAO.
     */
    suspend fun renderOfflineSnapshot(
        assetCatalog: AssetCatalog,
        timeline: RecordedTimeline,
        prototypeMode: RendererPrototypeMode,
        exportToGallery: Boolean = true,
    ): Result<CapturedSnapshot> = runCatching {
        val renderer = OfflineVideoRenderer(assetCatalog)
        val bitmap = renderer.renderSnapshotBitmap(timeline).getOrThrow()
        try {
            persistBitmap(
                bitmap = bitmap,
                palName = timeline.pal.displayName,
                prototypeMode = prototypeMode,
                exportToGallery = exportToGallery,
            ).getOrThrow()
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Renders a recorded timeline offline via headless Filament SwapChain:
     * - Opaque mode -> constant `30 FPS` H.264 + AAC `.mp4` (up to device-supported 4K) into `Movies/GloopiePet`
     * - Transparent BG mode -> `20 FPS` RGBA Animated `.webp` with true alpha channel into `Pictures/GloopiePet`
     */
    suspend fun renderOfflineTimelineToMp4(
        assetCatalog: AssetCatalog,
        timeline: RecordedTimeline,
        prototypeMode: RendererPrototypeMode,
        onProgress: (Float) -> Unit,
    ): Result<RecordedClip> = runCatching {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val safePal = timeline.pal.displayName.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val isAlphaWebp = timeline.captureSettings.transparentBackground
        val renderer = OfflineVideoRenderer(assetCatalog)

        val outFile: File
        val durationSec: Int
        if (isAlphaWebp) {
            outFile = File(recordingsDir, "${safePal}_Alpha_$stamp.webp")
            durationSec = renderer.renderTimelineToAnimatedWebp(timeline, outFile, onProgress).getOrThrow()
        } else {
            outFile = File(recordingsDir, "${safePal}_HD_$stamp.mp4")
            durationSec = renderer.renderTimelineToMp4(timeline, outFile, onProgress).getOrThrow()
        }

        if (!outFile.exists() || outFile.length() <= 512L) {
            runCatching { outFile.delete() }
            throw IllegalStateException("Rendered output was empty.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isAlphaWebp) {
                exportFileToMediaStore(outFile, "image/webp", "${Environment.DIRECTORY_PICTURES}/GloopiePet")
            } else {
                exportFileToMediaStore(outFile, "video/mp4", "${Environment.DIRECTORY_MOVIES}/GloopiePet")
            }
        }
        RecordedClip(
            id = UUID.randomUUID().toString(),
            filePath = outFile.absolutePath,
            fileName = outFile.name,
            durationSec = durationSec,
            timestampEpochMs = now,
            palName = timeline.pal.displayName,
            prototypeMode = prototypeMode,
            isTransparentWebp = isAlphaWebp,
        )
    }
}
