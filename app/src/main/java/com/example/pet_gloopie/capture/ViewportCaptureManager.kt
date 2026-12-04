package com.example.pet_gloopie.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import com.example.pet_gloopie.model.CapturedSnapshot
import com.example.pet_gloopie.model.RendererPrototypeMode
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Future video recording readiness state (persisted as design scaffolding for upcoming
 * portrait recording & clip-sharing features).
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
        title = "Viewport MP4 Recorder (Planned)",
        description = "Mirror Filament SwapChain frames into MediaCodec/MediaRecorder virtual surface for HUD-free portrait video.",
    ),
    MEDIA_PROJECTION_SCREEN(
        title = "Full Portrait Screen + HUD (Planned)",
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
}
