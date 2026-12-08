package com.example.pet_gloopie.capture

import android.content.ContentUris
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
import com.example.pet_gloopie.model.ExportedMediaInfo
import com.example.pet_gloopie.model.RecordedTimeline
import com.example.pet_gloopie.model.RendererPrototypeMode
import com.example.pet_gloopie.render.OfflineVideoRenderer
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Video/Photo capture pipeline capabilities described in the Capture settings sheet.
 */
enum class RecordingPipelineOption(
    val title: String,
    val description: String,
) {
    PIXEL_COPY_SNAPSHOT(
        title = "3D Snapshot -> DCIM/GloopiePet/PNG",
        description = "High-resolution offscreen render or hardware PixelCopy exported straight into DCIM/GloopiePet/PNG.",
    ),
    MEDIA_RECORDER_SURFACE(
        title = "Two-Pass HD Offline Recorder -> DCIM/GloopiePet/MP4",
        description = "Captures zero-lag 60Hz scene keyframes live, renders deterministic 30 FPS H.264 MP4 (or Alpha WebP into WebP/), and leaves zero app-private duplicates.",
    ),
    MEDIA_PROJECTION_SCREEN(
        title = "Full Portrait Screen + HUD (Future)",
        description = "Android MediaProjection capture recording both the 3D scene and Compose pet overlay.",
    ),
}

/**
 * Handles capturing high-resolution PNG snapshots, constant-FPS MP4 videos, and RGBA Animated
 * WebP cutouts directly into public `DCIM/GloopiePet/{PNG,MP4,WebP}/` folders with zero
 * permanent app-internal duplicate copies.
 */
class ViewportCaptureManager(private val context: Context) {

    companion object {
        const val REL_DIR_PNG = "DCIM/GloopiePet/PNG"
        const val REL_DIR_MP4 = "DCIM/GloopiePet/MP4"
        const val REL_DIR_WEBP = "DCIM/GloopiePet/WebP"
        private const val CAPTURE_PREFS = "gloopie_capture_prefs"
        private const val KEY_DCIM_MIGRATED = "dcim_migration_v1"
    }

    private val tempRenderDir: File = File(context.cacheDir, "gloopie_render_tmp").apply {
        mkdirs()
    }

    private class ActiveRecordingSession(
        val mediaRecorder: MediaRecorder,
        val recorderSurface: Surface,
        val tempOutputFile: File,
        val palName: String,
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
     * Purges any legacy hidden copies inside `filesDir/captures` & `filesDir/recordings` and runs
     * a one-time MediaStore migration of previous exports from `Pictures/GloopiePet` and
     * `Movies/GloopiePet` into `DCIM/GloopiePet/{PNG,MP4,WebP}/`.
     */
    fun migrateLegacyExportsAndPurgeAppPrivate() {
        runCatching { File(context.filesDir, "captures").deleteRecursively() }
        runCatching { File(context.filesDir, "recordings").deleteRecursively() }
        runCatching {
            tempRenderDir.listFiles()?.forEach { file ->
                if (System.currentTimeMillis() - file.lastModified() > 60_000L) {
                    file.delete()
                }
            }
        }

        val prefs = context.getSharedPreferences(CAPTURE_PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_DCIM_MIGRATED, false)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver

            // Migrate previous Pictures/GloopiePet PNGs & WebPs -> DCIM/GloopiePet/{PNG,WebP}
            runCatching {
                val projection = arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.MIME_TYPE,
                    MediaStore.Images.Media.RELATIVE_PATH,
                )
                resolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("%Pictures/GloopiePet%"),
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol).orEmpty()
                        val mime = cursor.getString(mimeCol).orEmpty()
                        val isWebp = name.endsWith(".webp", ignoreCase = true) || mime.equals("image/webp", ignoreCase = true)
                        val targetRel = if (isWebp) REL_DIR_WEBP else REL_DIR_PNG
                        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        runCatching {
                            val cv = ContentValues().apply {
                                put(MediaStore.MediaColumns.RELATIVE_PATH, targetRel)
                            }
                            resolver.update(uri, cv, null, null)
                        }
                    }
                }
            }

            // Migrate previous Movies/GloopiePet MP4s -> DCIM/GloopiePet/MP4
            runCatching {
                val projection = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.RELATIVE_PATH,
                )
                resolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("%Movies/GloopiePet%"),
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        runCatching {
                            val cv = ContentValues().apply {
                                put(MediaStore.MediaColumns.RELATIVE_PATH, REL_DIR_MP4)
                            }
                            resolver.update(uri, cv, null, null)
                        }
                    }
                }
            }
        }
        prefs.edit().putBoolean(KEY_DCIM_MIGRATED, true).apply()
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
     * Captures the live 3D [SurfaceView] via `PixelCopy` and exports the PNG straight into
     * `DCIM/GloopiePet/PNG` without keeping an app-private copy.
     */
    fun captureSurfaceSnapshot(
        surfaceView: SurfaceView,
        palName: String,
        onResult: (Result<ExportedMediaInfo>) -> Unit,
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
                        val saved = exportBitmapDirectlyToDcim(bitmap, palName)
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

    private fun exportBitmapDirectlyToDcim(
        bitmap: Bitmap,
        palName: String,
    ): Result<ExportedMediaInfo> = runCatching {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val safePal = palName.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "${safePal}_$stamp.png"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, REL_DIR_PNG)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry in $REL_DIR_PNG")
            runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: throw IllegalStateException("Unable to open output stream for $fileName")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }.onFailure { err ->
                resolver.delete(uri, null, null)
                throw err
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                "GloopiePet/PNG",
            ).apply { mkdirs() }
            FileOutputStream(File(dir, fileName)).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }

        ExportedMediaInfo(fileName = fileName, relativeFolder = REL_DIR_PNG)
    }

    /**
     * Starts HUD-free portrait H.264 MP4 recording of [surfaceView] (used by SceneView fallback).
     */
    fun startSurfaceRecording(
        surfaceView: SurfaceView,
        palName: String,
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
        val tempFile = File(tempRenderDir, "${safePal}_$stamp.mp4")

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
        recorder.setOutputFile(tempFile.absolutePath)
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
            tempOutputFile = tempFile,
            palName = palName,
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

                if (!surfaceView.isAttachedToWindow || !surfaceView.holder.surface.isValid) return
                if (!session.copyInFlight.compareAndSet(false, true)) return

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
     * Finalizes active surface recording, exports straight to `DCIM/GloopiePet/MP4`, and deletes
     * the temporary cache file immediately.
     */
    fun stopSurfaceRecording(): Result<ExportedMediaInfo> = runCatching {
        val session = activeRecording
            ?: throw IllegalStateException("No active video recording to stop.")
        activeRecording = null
        session.isStopping.set(true)

        var waitMs = 0
        while (session.copyInFlight.get() && waitMs < 250) {
            Thread.sleep(10L)
            waitMs += 10
        }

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

        try {
            if (stopError != null || !session.tempOutputFile.exists() || session.tempOutputFile.length() <= 1024L) {
                throw stopError ?: IllegalStateException("Recording was too short to save.")
            }
            exportTempFileToDcim(session.tempOutputFile, "video/mp4", REL_DIR_MP4)
            val elapsedSec = ((System.currentTimeMillis() - session.startTimeMs + 500L) / 1000L)
                .toInt()
                .coerceAtLeast(1)
            ExportedMediaInfo(
                fileName = session.tempOutputFile.name,
                relativeFolder = REL_DIR_MP4,
                durationSec = elapsedSec,
            )
        } finally {
            runCatching { session.tempOutputFile.delete() }
        }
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
        runCatching { session.tempOutputFile.delete() }
    }

    private fun exportTempFileToDcim(file: File, mimeType: String, relativeDir: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry in $relativeDir")
            runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Unable to open MediaStore output stream")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }.onFailure { err ->
                resolver.delete(uri, null, null)
                throw err
            }
        } else {
            @Suppress("DEPRECATION")
            val sub = relativeDir.removePrefix("DCIM/")
            val destDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), sub).apply {
                mkdirs()
            }
            file.copyTo(File(destDir, file.name), overwrite = true)
        }
    }

    /**
     * Renders a single high-resolution (`720p..4K`, opaque or RGBA alpha-transparent) snapshot PNG
     * cleanly offscreen and exports directly into `DCIM/GloopiePet/PNG`.
     */
    suspend fun renderOfflineSnapshot(
        assetCatalog: AssetCatalog,
        timeline: RecordedTimeline,
    ): Result<ExportedMediaInfo> = runCatching {
        val renderer = OfflineVideoRenderer(assetCatalog)
        val bitmap = renderer.renderSnapshotBitmap(timeline).getOrThrow()
        try {
            exportBitmapDirectlyToDcim(bitmap, timeline.pal.displayName).getOrThrow()
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Renders a recorded timeline offline via headless Filament SwapChain, exports straight into
     * `DCIM/GloopiePet/MP4` (or `DCIM/GloopiePet/WebP` when transparent), and deletes temp files.
     */
    suspend fun renderOfflineTimelineToDcim(
        assetCatalog: AssetCatalog,
        timeline: RecordedTimeline,
        onProgress: (Float) -> Unit,
    ): Result<ExportedMediaInfo> = runCatching {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val safePal = timeline.pal.displayName.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val isAlphaWebp = timeline.captureSettings.transparentBackground
        val renderer = OfflineVideoRenderer(assetCatalog)

        val tempFile = if (isAlphaWebp) {
            File(tempRenderDir, "${safePal}_Alpha_$stamp.webp")
        } else {
            File(tempRenderDir, "${safePal}_HD_$stamp.mp4")
        }
        try {
            val durationSec = if (isAlphaWebp) {
                renderer.renderTimelineToAnimatedWebp(timeline, tempFile, onProgress).getOrThrow()
            } else {
                renderer.renderTimelineToMp4(timeline, tempFile, onProgress).getOrThrow()
            }
            if (!tempFile.exists() || tempFile.length() <= 512L) {
                throw IllegalStateException("Rendered output was empty.")
            }
            val targetDir = if (isAlphaWebp) REL_DIR_WEBP else REL_DIR_MP4
            val mime = if (isAlphaWebp) "image/webp" else "video/mp4"
            exportTempFileToDcim(tempFile, mime, targetDir)
            ExportedMediaInfo(
                fileName = tempFile.name,
                relativeFolder = targetDir,
                durationSec = durationSec,
                isTransparentWebp = isAlphaWebp,
            )
        } finally {
            runCatching { tempFile.delete() }
        }
    }
}
