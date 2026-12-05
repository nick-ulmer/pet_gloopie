plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.pet_gloopie"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.pet_gloopie"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }

    compileOptions {
        // SceneView 4.x targets Java 21 bytecode; aligning Java & Kotlin to 21 ensures
        // compatibility with both SceneView 4.79.0 and modern Filament AARs.
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    androidResources {
        // Prevent AAPT from compressing binary 3D/shader/lighting/audio assets so Filament,
        // SceneView, and SoundPool can memory-map or openFd them directly without decompression.
        noCompress += listOf("glb", "gltf", "ktx", "filamat", "wav", "ogg", "mp3")
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // 3D Rendering Engines (kept side-by-side across prototypes so we can compare & prune):
    // 1) Direct Google Filament (Engine, ModelViewer, gltfio, filament-utils, runtime filamat shaders)
    implementation(libs.filament.android)
    implementation(libs.filament.utils.android)
    implementation(libs.gltfio.android)
    implementation(libs.filamat.android)
    // 2) Declarative SceneView Compose wrapper built atop Filament 1.77.3
    implementation(libs.sceneview)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
