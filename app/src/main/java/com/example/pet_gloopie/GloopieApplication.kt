package com.example.pet_gloopie

import android.app.Application
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.utils.Utils

/**
 * Custom [Application] entry point initializing Google Filament's native JNI libraries once
 * before any 3D viewport (`ModelViewer`, `Engine`, `SceneView`, or `MaterialBuilder`) runs.
 *
 * Why this lives in [Application.onCreate] instead of individual Activities/Composables:
 * - `Utils.init()` loads `libfilament-jni.so`, `libgltfio-jni.so`, and `libfilament-utils-jni.so`.
 * - `MaterialBuilder.init()` initializes Filament's runtime shader compiler (`libfilamat-jni.so`),
 *   which must be initialized once per process before constructing any dynamic `MaterialBuilder`
 *   shaders (and stays safe to initialize once alongside `MaterialBuilder.shutdown()` only at
 *   process end if needed).
 */
class GloopieApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Utils.init()
        MaterialBuilder.init()
    }
}
