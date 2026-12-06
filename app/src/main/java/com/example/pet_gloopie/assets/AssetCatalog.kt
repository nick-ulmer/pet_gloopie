package com.example.pet_gloopie.assets

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.pet_gloopie.model.CustomAnimationEntry
import com.example.pet_gloopie.model.CustomPoseEntry
import com.example.pet_gloopie.model.EnvironmentOption
import com.example.pet_gloopie.model.PalAssetOption
import com.example.pet_gloopie.model.PoseSourceCategory
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Discovers, loads, and manages 3D `.glb` assets and Pal icons across three sources:
 * 1. **Real Palworld exports dropped into `app/src/main/assets/pals/`** (highest priority
 *    for Gloopie and Gloopie Primo when supplied by the owner).
 * 2. **Bundled procedural placeholders in `app/src/main/assets/placeholders/`** so the app
 *    compiles, launches, animates, and supports full testing out of the box.
 * 3. **Runtime user-imported `.glb` files** copied from device storage (`Downloads/`, etc.)
 *    into `context.filesDir/imported_models/` via Android's Storage Access Framework (`OpenDocument`).
 *
 * Notice: Filament's `AssetLoader` requires a **direct `ByteBuffer`** (or heap `ByteBuffer`
 * backed by an array whose `.remaining()` covers the full `.glb`). Wrapping a `ByteArray`
 * with `ByteBuffer.wrap(bytes)` works with `gltfio.AssetLoader.createAsset(buffer)`.
 */
class AssetCatalog(private val context: Context) {

    private val importedModelsDir: File = File(context.filesDir, "imported_models").apply {
        mkdirs()
    }

    /** Dedicated on-device storage for custom user / Blender poses (separate from Palworld native assets). */
    val customPosesDir: File = File(context.filesDir, "custom_poses").apply {
        mkdirs()
    }

    /** Dedicated on-device storage for custom user / Blender animations (separate from Palworld native clips). */
    val customAnimationsDir: File = File(context.filesDir, "custom_animations").apply {
        mkdirs()
    }

    /**
     * Checks whether a given asset path exists inside the APK's `assets/` folder.
     */
    fun assetExists(assetPath: String): Boolean {
        return try {
            context.assets.open(assetPath).use { true }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Builds the complete list of available Pals:
     * - Built-in Gloopie (prefers `pals/gloopie/gloopie.glb`, falls back to placeholder)
     * - Built-in Gloopie Primo (prefers `pals/gloopie_primo/gloopie_primo.glb`, falls back to placeholder)
     * - Any custom `.glb` models imported by the user at runtime.
     */
    fun loadPalCatalog(): List<PalAssetOption> {
        val realGloopiePath = "pals/gloopie/gloopie.glb"
        val realGloopieIcon = "pals/gloopie/icon.png"
        val fallbackGloopieIcon = "placeholders/icon_gloopie_placeholder.png"
        val hasRealGloopie = assetExists(realGloopiePath)

        val realPrimoPath = "pals/gloopie_primo/gloopie_primo.glb"
        val realPrimoIcon = "pals/gloopie_primo/icon.png"
        val fallbackPrimoIcon = "placeholders/icon_primo_placeholder.png"
        val hasRealPrimo = assetExists(realPrimoPath)

        val builtInPals = listOf(
            PalAssetOption(
                id = "pal_gloopie",
                displayName = "Gloopie",
                internalCodename = "OctopusGirl",
                assetPath = if (hasRealGloopie) realGloopiePath else "placeholders/gloopie_placeholder.glb",
                localFilePath = null,
                iconAssetPath = when {
                    assetExists(realGloopieIcon) -> realGloopieIcon
                    assetExists(fallbackGloopieIcon) -> fallbackGloopieIcon
                    else -> null
                },
                isPlaceholder = !hasRealGloopie,
                isUserImported = false,
                accentHex = 0xFF38B6FF,
                tagline = if (hasRealGloopie) {
                    "Palworld Export (OctopusGirl)"
                } else {
                    "Rigged Placeholder (7 animations)"
                },
            ),
            PalAssetOption(
                id = "pal_gloopie_primo",
                displayName = "Gloopie Primo",
                internalCodename = "OctopusGirl_Primo",
                assetPath = if (hasRealPrimo) realPrimoPath else "placeholders/gloopie_primo_placeholder.glb",
                localFilePath = null,
                iconAssetPath = when {
                    assetExists(realPrimoIcon) -> realPrimoIcon
                    assetExists(fallbackPrimoIcon) -> fallbackPrimoIcon
                    else -> null
                },
                isPlaceholder = !hasRealPrimo,
                isUserImported = false,
                accentHex = 0xFFFF5E9A,
                tagline = if (hasRealPrimo) {
                    "Palworld Export (Primo)"
                } else {
                    "Rigged Placeholder (7 animations)"
                },
            ),
        )

        val importedPals = importedModelsDir
            .listFiles { file -> file.isFile && file.extension.equals("glb", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                PalAssetOption(
                    id = "import_${file.nameWithoutExtension}",
                    displayName = file.nameWithoutExtension.replace('_', ' '),
                    internalCodename = file.name,
                    assetPath = null,
                    localFilePath = file.absolutePath,
                    iconAssetPath = null,
                    isPlaceholder = false,
                    isUserImported = true,
                    accentHex = 0xFF66E2B4,
                    tagline = "Imported .GLB (${file.length() / 1024} KB)",
                )
            }
            ?: emptyList()

        return builtInPals + importedPals
    }

    /**
     * Builds the selectable scenic environments for Milestone 1 & Pet World mode.
     * Automatically prefers custom user-supplied `.glb` dioramas under `assets/environments/custom/`
     * if present, otherwise loads our stylized procedural dioramas.
     */
    fun loadEnvironmentCatalog(): List<EnvironmentOption> {
        val customMeadow = "environments/custom/meadow.glb"
        val customBeach = "environments/custom/beach.glb"
        val customLagoon = "environments/custom/lagoon.glb"
        val hasCustomMeadow = assetExists(customMeadow)
        val hasCustomBeach = assetExists(customBeach)
        val hasCustomLagoon = assetExists(customLagoon)

        return listOf(
            EnvironmentOption(
                id = "env_meadow",
                displayName = "Sunny Meadow",
                glbAssetPath = if (hasCustomMeadow) customMeadow else "placeholders/env_meadow_placeholder.glb",
                isPlaceholder = !hasCustomMeadow,
                backgroundTopHex = 0xFF7CC6FE,
                backgroundBottomHex = 0xFFD9F4FF,
                description = "Grassy hill, sparkling pond, wildflowers & rounded trees",
            ),
            EnvironmentOption(
                id = "env_beach",
                displayName = "Coral Cove",
                glbAssetPath = if (hasCustomBeach) customBeach else "placeholders/env_beach_placeholder.glb",
                isPlaceholder = !hasCustomBeach,
                backgroundTopHex = 0xFF42B4F5,
                backgroundBottomHex = 0xFFFFEFC7,
                description = "Warm sandy bank, shallow turquoise lagoon & palms",
            ),
            EnvironmentOption(
                id = "env_lagoon",
                displayName = "Starlight Lagoon",
                glbAssetPath = if (hasCustomLagoon) customLagoon else "placeholders/env_lagoon_placeholder.glb",
                isPlaceholder = !hasCustomLagoon,
                backgroundTopHex = 0xFF15254A,
                backgroundBottomHex = 0xFF28608A,
                description = "Bioluminescent tidepool, glowing corals & crystal rocks",
            ),
            EnvironmentOption(
                id = "env_studio",
                displayName = "Clean Studio",
                glbAssetPath = null,
                isPlaceholder = false,
                backgroundTopHex = 0xFF1D2436,
                backgroundBottomHex = 0xFF2D3954,
                description = "Distraction-free showcase backdrop for inspecting models & shaders",
            ),
        )
    }

    /**
     * Resolves a care button icon PNG: prefers real extracted Palworld icons under `icons_and_ui/`
     * and falls back to our generated placeholder PNGs when needed.
     */
    fun resolveCareIconPath(interactionName: String): String? {
        val candidates = when (interactionName.lowercase()) {
            "feed" -> listOf(
                "icons_and_ui/items_and_food/food_berries.png",
                "icons_and_ui/berry.png",
                "placeholders/icon_berry_placeholder.png",
            )
            "cake" -> listOf(
                "icons_and_ui/items_and_food/food_cake.png",
                "icons_and_ui/items_and_food/food_berries.png",
            )
            "play" -> listOf(
                "icons_and_ui/items_and_food/palsphere_normal.png",
                "icons_and_ui/ball.png",
                "placeholders/icon_ball_placeholder.png",
            )
            "bed" -> listOf("icons_and_ui/care_and_status/icon_bed.png")
            "splash" -> listOf(
                "icons_and_ui/items_and_food/item_water_bucket.png",
                "icons_and_ui/care_and_status/icon_watering.png",
            )
            "inkjet" -> listOf("icons_and_ui/elements/element_dark.png")
            "jump" -> listOf("icons_and_ui/care_and_status/icon_rare_lucky.png")
            else -> listOf("icons_and_ui/${interactionName.lowercase()}.png")
        }
        return candidates.firstOrNull { assetExists(it) }
    }

    /**
     * Resolves extracted 2x4 eye expression sprite atlas PNG (`eye_atlas.png`) for a built-in Pal.
     */
    fun resolveEyeAtlasPath(palId: String): String? {
        val path = when (palId) {
            "pal_gloopie" -> "pals/gloopie/eye_atlas.png"
            "pal_gloopie_primo" -> "pals/gloopie_primo/eye_atlas.png"
            else -> null
        }
        return path?.takeIf { assetExists(it) }
    }

    /**
     * Resolves element badge PNGs for a built-in Pal (`Water`/`Dark` for Gloopie,
     * `Water`/`Neutral` for Gloopie Primo).
     */
    fun resolveElementBadgePaths(palId: String): List<String> {
        val candidates = when (palId) {
            "pal_gloopie" -> listOf(
                "icons_and_ui/elements/element_water.png",
                "icons_and_ui/elements/element_dark.png",
            )
            "pal_gloopie_primo" -> listOf(
                "icons_and_ui/elements/element_water.png",
                "icons_and_ui/elements/element_neutral.png",
            )
            else -> emptyList()
        }
        return candidates.filter { assetExists(it) }
    }

    /**
     * Resolves an interactive 3D prop `.glb`: prefers real Palworld props imported into
     * `assets/props/` before falling back to our bundled procedural prop placeholders.
     */
    fun resolvePropAssetPath(defaultPlaceholderPath: String): String {
        val candidates = when {
            defaultPlaceholderPath.contains("cake") -> listOf("props/cake_set.glb", "props/berry_red.glb", "placeholders/prop_berry_placeholder.glb")
            defaultPlaceholderPath.contains("bed") -> listOf("props/pal_bed_primitive.glb", "props/japanese_cushion.glb", "placeholders/prop_cushion_placeholder.glb")
            defaultPlaceholderPath.contains("berry") -> listOf("props/berry_red.glb", "props/berry.glb")
            defaultPlaceholderPath.contains("ball") -> listOf("props/pal_sphere.glb", "props/ball.glb")
            defaultPlaceholderPath.contains("cushion") -> listOf("props/japanese_cushion.glb", "props/cushion.glb")
            defaultPlaceholderPath.contains("pool") -> listOf("props/water_pool.glb", "placeholders/prop_water_pool_placeholder.glb")
            defaultPlaceholderPath.contains("sponge") -> listOf("props/sponge.glb")
            else -> emptyList()
        }
        return candidates.firstOrNull { assetExists(it) } ?: defaultPlaceholderPath
    }

    /** Resolves audio variants for both care interactions and toybox actions. */
    fun resolveSoundAssetPaths(cueKey: String): List<String> {
        val normalized = cueKey.lowercase()
        val customCandidates = when (normalized) {
            "pet", "jump", "wave", "levelup" -> listOf(
                "audio/custom/octopusgirl_cry_joy.wav",
                "audio/custom/octopusgirl_cry_extra.wav",
            )
            "eat", "cake" -> listOf(
                "audio/custom/octopusgirl_cry_extra.wav",
                "audio/custom/octopusgirl_cry_joy.wav",
            )
            "play" -> listOf(
                "audio/custom/octopusgirl_cry_joy.wav",
                "audio/custom/octopusgirl_cry_extra.wav",
            )
            "nap", "bed" -> listOf(
                "audio/custom/octopusgirl_cry_sorrow.wav",
                "audio/custom/octopusgirl_cry_extra.wav",
            )
            "pickup" -> listOf(
                "audio/custom/octopusgirl_cry_sorrow.wav",
                "audio/custom/octopusgirl_cry_pain.wav",
            )
            "putdown", "drop" -> listOf(
                "audio/custom/octopusgirl_cry_joy.wav",
                "audio/custom/octopusgirl_cry_extra.wav",
            )
            "bonk", "hit" -> listOf(
                "audio/custom/octopusgirl_cry_pain.wav",
                "audio/custom/octopusgirl_cry_anger.wav",
            )
            "splash", "inkjet" -> listOf(
                "audio/custom/octopusgirl_inkjet_attack.wav",
                "audio/custom/octopusgirl_inkjet_smoke.wav",
            )
            else -> emptyList()
        } + listOf(
            "audio/custom/$normalized.ogg",
            "audio/custom/$normalized.wav",
        )

        val existingCustom = customCandidates.filter { assetExists(it) }.distinct()
        if (existingCustom.isNotEmpty()) return existingCustom

        val fallbackKey = when (normalized) {
            "cake" -> "eat"
            "bed" -> "nap"
            "pickup" -> "nap"
            "putdown", "drop" -> "wave"
            "inkjet" -> "splash"
            "jump", "bonk", "hit" -> "play"
            else -> normalized
        }
        val fallback = "placeholders/sfx_$fallbackKey.wav"
        return if (assetExists(fallback)) listOf(fallback) else emptyList()
    }

    fun resolveSoundAssetPath(cueKey: String): String? =
        resolveSoundAssetPaths(cueKey).firstOrNull()

    /**
     * Reads a Pal `.glb` (from APK assets or imported local file) into a [ByteBuffer]
     * ready for Filament `AssetLoader` / `ModelViewer`.
     */
    fun readPalGlbBytes(pal: PalAssetOption): ByteBuffer {
        val bytes = when {
            pal.localFilePath != null -> File(pal.localFilePath).readBytes()
            pal.assetPath != null -> context.assets.open(pal.assetPath).use { it.readBytes() }
            else -> throw IllegalStateException("Pal '${pal.displayName}' has neither assetPath nor localFilePath.")
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    /**
     * Reads any APK asset path (environment diorama or prop `.glb`) into a [ByteBuffer].
     */
    fun readAssetBytes(assetPath: String): ByteBuffer {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    /**
     * Imports a user-selected `.glb` URI (from Android's file picker) into internal app storage,
     * validates the glTF binary magic header (`0x46546C67` = `"glTF"`), and returns the new
     * [PalAssetOption] ready for immediate rendering.
     */
    fun importGlbFromUri(uri: Uri): Result<PalAssetOption> = runCatching {
        val resolvedName = queryDisplayName(uri) ?: "custom_pal_${UUID.randomUUID().toString().take(6)}.glb"
        val cleanBaseName = resolvedName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "custom_pal" }

        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Could not open selected file URI.")

        require(GlbHeaderValidator.isValidGlb(bytes)) {
            "Selected file is not a valid binary glTF 2.0 (.glb) file."
        }

        val destFile = File(importedModelsDir, "$cleanBaseName.glb")
        destFile.writeBytes(bytes)

        PalAssetOption(
            id = "import_${destFile.nameWithoutExtension}",
            displayName = destFile.nameWithoutExtension.replace('_', ' '),
            internalCodename = destFile.name,
            assetPath = null,
            localFilePath = destFile.absolutePath,
            iconAssetPath = null,
            isPlaceholder = false,
            isUserImported = true,
            accentHex = 0xFF66E2B4,
            tagline = "Imported .GLB (${destFile.length() / 1024} KB)",
        )
    }

    /**
     * Deletes a previously user-imported `.glb` file from internal storage.
     */
    fun deleteImportedPal(pal: PalAssetOption): Boolean {
        val path = pal.localFilePath ?: return false
        return File(path).delete()
    }

    fun listBundledCustomPoseFiles(): List<String> {
        return runCatching {
            context.assets.list("custom/poses")
                ?.filter { it.endsWith(".glb", ignoreCase = true) || it.endsWith(".json", ignoreCase = true) }
                ?.sorted()
                ?.map { "custom/poses/$it" }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun listBundledCustomAnimationFiles(): List<String> {
        return runCatching {
            context.assets.list("custom/animations")
                ?.filter { it.endsWith(".glb", ignoreCase = true) }
                ?.sorted()
                ?.map { "custom/animations/$it" }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun listLocalCustomPoseFiles(): List<File> {
        return customPosesDir.listFiles { f ->
            f.isFile && (f.extension.equals("glb", ignoreCase = true) || f.extension.equals("json", ignoreCase = true))
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun listLocalCustomAnimationFiles(): List<File> {
        return customAnimationsDir.listFiles { f ->
            f.isFile && f.extension.equals("glb", ignoreCase = true)
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun importCustomGlbToFolder(uri: Uri, targetDir: File): Result<File> = runCatching {
        val resolvedName = queryDisplayName(uri) ?: "custom_${UUID.randomUUID().toString().take(6)}.glb"
        val cleanBaseName = resolvedName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "custom_asset" }

        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Could not open selected file URI.")

        require(GlbHeaderValidator.isValidGlb(bytes)) {
            "Selected file is not a valid binary glTF 2.0 (.glb) file."
        }

        val destFile = File(targetDir, "$cleanBaseName.glb")
        destFile.writeBytes(bytes)
        destFile
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }
}

/**
 * Lightweight, pure-Kotlin binary glTF 2.0 (`.glb`) header validator.
 * Checks the 12-byte GLB header: magic `0x46546C67` ("glTF"), version `2`, and declared length.
 */
object GlbHeaderValidator {
    private const val GLB_MAGIC_LE = 0x46546C67 // 'g','l','T','F' in little-endian uint32

    fun isValidGlb(bytes: ByteArray): Boolean {
        if (bytes.size < 20) return false
        val bb = ByteBuffer.wrap(bytes, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        val version = bb.int
        val declaredLength = bb.int
        return magic == GLB_MAGIC_LE && version == 2 && declaredLength > 12 && declaredLength <= bytes.size
    }
}
