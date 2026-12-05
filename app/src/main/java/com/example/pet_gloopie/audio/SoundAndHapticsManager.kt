package com.example.pet_gloopie.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.pet_gloopie.assets.AssetCatalog
import com.example.pet_gloopie.model.PetInteraction
import kotlin.random.Random

/**
 * Low-latency `SoundPool` sound effects + subtle tactile haptic feedback manager.
 *
 * Why `SoundPool` instead of `MediaPlayer`:
 * Virtual pet interactions (petting, snacking, ball bounces, button taps) fire rapidly and
 * sometimes overlap. `SoundPool` decodes short `.wav`/`.ogg` clips into memory once and mixes
 * up to 4 concurrent streams cleanly with sub-20ms trigger latency.
 *
 * Asset priority:
 * Automatically prefers extracted Palworld audio placed in `app/src/main/assets/audio/custom/`
 * (`pet.ogg|.wav`, `eat.ogg|.wav`, etc.) and falls back to our generated procedural aquatic
 * `.wav` chimes in `app/src/main/assets/placeholders/`.
 */
class SoundAndHapticsManager(
    private val context: Context,
    assetCatalog: AssetCatalog,
) {
    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val soundIdsByCue = mutableMapOf<String, List<Int>>()
    private val assetPathBySoundId = mutableMapOf<Int, String>()
    private val readySoundIds = mutableSetOf<Int>()

    /** Optional hook notified with resolved `.wav`/audio asset path whenever an unmuted cue plays. */
    var onSoundTriggeredForRecording: ((String) -> Unit)? = null

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                synchronized(readySoundIds) {
                    readySoundIds.add(sampleId)
                }
            }
        }

        val loadedIdByAssetPath = mutableMapOf<String, Int>()
        val cues = listOf(
            "pet", "eat", "cake", "play", "nap", "bed", "wave",
            "splash", "inkjet", "jump", "bonk", "pickup", "putdown", "levelup",
        )
        for (cue in cues) {
            val paths = assetCatalog.resolveSoundAssetPaths(cue)
            val ids = mutableListOf<Int>()
            for (assetPath in paths) {
                val existingId = loadedIdByAssetPath[assetPath]
                if (existingId != null) {
                    ids.add(existingId)
                    continue
                }
                runCatching {
                    context.assets.openFd(assetPath).use { afd ->
                        val loadedId = soundPool.load(afd, 1)
                        loadedIdByAssetPath[assetPath] = loadedId
                        assetPathBySoundId[loadedId] = assetPath
                        ids.add(loadedId)
                    }
                }
            }
            if (ids.isNotEmpty()) {
                soundIdsByCue[cue] = ids
            }
        }
    }

    /** Plays the sound cue mapped to a virtual-pet care button, unless muted. */
    fun playInteraction(interaction: PetInteraction, muted: Boolean) {
        val cue = when (interaction) {
            PetInteraction.PET -> "pet"
            PetInteraction.FEED -> "eat"
            PetInteraction.CAKE -> "cake"
            PetInteraction.PLAY -> "play"
            PetInteraction.NAP -> "nap"
            PetInteraction.BED -> "bed"
            PetInteraction.WAVE -> "wave"
            PetInteraction.SPLASH -> "splash"
            PetInteraction.PICK_UP -> "pickup"
            PetInteraction.INKJET -> "inkjet"
            PetInteraction.JUMP -> "jump"
            PetInteraction.BONK -> "bonk"
        }
        playInteractionKey(cue, muted, lightHaptic = interaction == PetInteraction.WAVE)
    }

    fun playInteractionKey(cue: String, muted: Boolean, lightHaptic: Boolean = true) {
        if (!muted) {
            val pitchJitter = Random.nextFloat() * 0.08f + 0.96f
            playCue(cue, volume = 0.85f, rate = pitchJitter)
        }
        triggerHaptic(light = lightHaptic)
    }

    /** Plays a celebratory chime and crisp double-pulse haptic when the pet levels up. */
    fun playLevelUp(muted: Boolean) {
        if (!muted) {
            playCue("levelup", volume = 0.95f, rate = 1.0f)
        }
        triggerHaptic(light = false)
    }

    /** Plays a gentle chirp on 3D tap-to-pet GPU picking hits. */
    fun playTapPet(muted: Boolean) {
        if (!muted) {
            val pitchJitter = Random.nextFloat() * 0.10f + 0.98f
            playCue("pet", volume = 0.78f, rate = pitchJitter)
        }
        triggerHaptic(light = true)
    }

    /** Plays a crisp confirmation chirp when capturing a PNG photo or starting/stopping video. */
    fun playCaptureCue(muted: Boolean) {
        if (!muted) {
            playCue("wave", volume = 0.65f, rate = 1.18f)
        }
        triggerHaptic(light = true)
    }

    private fun playCue(cue: String, volume: Float, rate: Float) {
        val candidates = soundIdsByCue[cue].orEmpty()
        if (candidates.isEmpty()) return
        val readyChoices = synchronized(readySoundIds) {
            candidates.filter { readySoundIds.contains(it) }
        }
        if (readyChoices.isEmpty()) return
        val chosenId = readyChoices[Random.nextInt(readyChoices.size)]
        soundPool.play(chosenId, volume, volume, 1, 0, rate)
        assetPathBySoundId[chosenId]?.let { path ->
            onSoundTriggeredForRecording?.invoke(path)
        }
    }

    fun triggerHaptic(light: Boolean = true) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            val durationMs = if (light) 14L else 28L
            val amplitude = if (light) 85 else 185
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
        }
    }

    fun release() {
        runCatching { soundPool.release() }
    }
}
