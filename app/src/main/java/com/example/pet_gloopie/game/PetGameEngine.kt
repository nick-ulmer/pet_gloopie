package com.example.pet_gloopie.game

import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.TimeOfDayMode
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/**
 * Result returned whenever the player performs a care interaction or pet event.
 *
 * @property updatedStats The new clamped [PetStats] after applying deltas and XP/level logic.
 * @property triggeredAction Which semantic [PetActionState] the 3D character should play next.
 * @property actionDurationSec How long the transient reaction clip/prop should remain active before
 *           returning smoothly to idle or sleeping.
 * @property reactionBubble Short floating feedback shown above the 3D stage (e.g., `"Yum! +24 Hunger"`).
 * @property leveledUp True if this action pushed the Pal to a higher bonding level.
 */
data class PetInteractionResult(
    val updatedStats: PetStats,
    val triggeredAction: PetActionState,
    val actionDurationSec: Float,
    val reactionBubble: String,
    val leveledUp: Boolean,
)

/**
 * Computed 3D scene lighting profile produced by [PetGameEngine.resolveLighting].
 *
 * Both Direct Filament and SceneView renderers consume these parameters so morning, afternoon,
 * golden hour, and starlight night look consistent regardless of which prototype engine is active.
 */
data class SceneLightingProfile(
    val effectivePeriodLabel: String,
    val sunDirection: FloatArray,
    val sunColorRgb: FloatArray,
    val sunIntensityLux: Float,
    val indirectIntensity: Float,
    val skyTopColorHex: Long,
    val skyBottomColorHex: Long,
    val isNight: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SceneLightingProfile) return false
        return effectivePeriodLabel == other.effectivePeriodLabel &&
            sunDirection.contentEquals(other.sunDirection) &&
            sunColorRgb.contentEquals(other.sunColorRgb) &&
            sunIntensityLux == other.sunIntensityLux &&
            indirectIntensity == other.indirectIntensity &&
            skyTopColorHex == other.skyTopColorHex &&
            skyBottomColorHex == other.skyBottomColorHex &&
            isNight == other.isNight
    }

    override fun hashCode(): Int {
        var result = effectivePeriodLabel.hashCode()
        result = 31 * result + sunDirection.contentHashCode()
        result = 31 * result + sunColorRgb.contentHashCode()
        result = 31 * result + sunIntensityLux.hashCode()
        result = 31 * result + indirectIntensity.hashCode()
        result = 31 * result + skyTopColorHex.hashCode()
        result = 31 * result + skyBottomColorHex.hashCode()
        result = 31 * result + isNight.hashCode()
        return result
    }
}

/**
 * Pure-Kotlin virtual pet simulation engine.
 *
 * Keeps all stat decay, care-action balancing, level-up progression, mood summaries, and
 * day/night lighting calculations deterministic and independent of Android Views so everything
 * can be verified directly with fast JVM unit tests.
 */
object PetGameEngine {

    private const val MAX_STAT = 100f
    private const val MIN_STAT = 0f
    private const val MAX_OFFLINE_DECAY_HOURS = 12.0f

    /**
     * XP required to advance from [level] to `level + 1`.
     */
    fun xpForNextLevel(level: Int): Int = 60 + (level - 1) * 40

    /**
     * Advances [stats] based on real wall-clock time elapsed since [PetStats.lastUpdatedEpochMs].
     *
     * Decay rules (per hour):
     * - Awake: hunger -4.5/hr, energy -3.8/hr, cleanliness -2.2/hr, mood -2.5/hr (faster if hungry/tired).
     * - Sleeping: energy +16.0/hr (recovers!), hunger -2.0/hr, mood +1.5/hr.
     * - Offline elapsed time is capped at [MAX_OFFLINE_DECAY_HOURS] so returning after several days
     *   never bottoms out every stat to zero unfairly.
     */
    fun applyElapsedTime(stats: PetStats, nowEpochMs: Long): PetStats {
        val elapsedMs = (nowEpochMs - stats.lastUpdatedEpochMs).coerceAtLeast(0L)
        if (elapsedMs < 2_000L) return stats

        val hours = (elapsedMs / 3_600_000.0f).coerceAtMost(MAX_OFFLINE_DECAY_HOURS)

        val newHunger = (stats.hunger - (if (stats.isSleeping) 2.0f else 4.5f) * hours)
            .coerceIn(MIN_STAT, MAX_STAT)
        val newEnergy = if (stats.isSleeping) {
            (stats.energy + 16.0f * hours).coerceIn(MIN_STAT, MAX_STAT)
        } else {
            (stats.energy - 3.8f * hours).coerceIn(MIN_STAT, MAX_STAT)
        }
        val newCleanliness = (stats.cleanliness - 2.2f * hours).coerceIn(MIN_STAT, MAX_STAT)

        val lowNeedsPenalty = (if (newHunger < 25f) 3.0f else 0f) + (if (newEnergy < 20f) 2.5f else 0f)
        val moodDelta = if (stats.isSleeping) 1.5f * hours else -(2.5f + lowNeedsPenalty) * hours
        val newMood = (stats.mood + moodDelta).coerceIn(MIN_STAT, MAX_STAT)

        // Automatically wake up if energy hits full while sleeping
        val stillSleeping = stats.isSleeping && newEnergy < 99.5f

        return stats.copy(
            hunger = newHunger,
            energy = newEnergy,
            cleanliness = newCleanliness,
            mood = newMood,
            isSleeping = stillSleeping,
            lastUpdatedEpochMs = nowEpochMs,
        )
    }

    /**
     * Executes a player care interaction ([PetInteraction]) and returns the new state + animation cue.
     */
    fun performInteraction(
        currentStats: PetStats,
        interaction: PetInteraction,
        nowEpochMs: Long,
    ): PetInteractionResult {
        val synced = applyElapsedTime(currentStats, nowEpochMs)

        var hunger = synced.hunger
        var mood = synced.mood
        var energy = synced.energy
        var affection = synced.affection
        var cleanliness = synced.cleanliness
        var isSleeping = synced.isSleeping
        var xpGain = 10
        var durationSec = 2.2f
        var triggeredState = interaction.targetActionState
        val bubble: String

        when (interaction) {
            PetInteraction.PET -> {
                isSleeping = false
                mood = (mood + 12f).coerceIn(MIN_STAT, MAX_STAT)
                affection = (affection + 8f).coerceIn(MIN_STAT, MAX_STAT)
                xpGain = 12
                durationSec = 2.0f
                bubble = "Happy squishes! +12 Mood, +8 Bond"
            }

            PetInteraction.FEED -> {
                isSleeping = false
                if (hunger >= 96f) {
                    mood = (mood + 3f).coerceIn(MIN_STAT, MAX_STAT)
                    xpGain = 5
                    durationSec = 1.8f
                    triggeredState = PetActionState.WAVE
                    bubble = "Already full! Saved the Aqua Berry"
                } else {
                    hunger = (hunger + 26f).coerceIn(MIN_STAT, MAX_STAT)
                    mood = (mood + 7f).coerceIn(MIN_STAT, MAX_STAT)
                    energy = (energy + 6f).coerceIn(MIN_STAT, MAX_STAT)
                    affection = (affection + 5f).coerceIn(MIN_STAT, MAX_STAT)
                    cleanliness = (cleanliness - 4f).coerceIn(MIN_STAT, MAX_STAT)
                    xpGain = 16
                    durationSec = 2.6f
                    bubble = "Yum! Aqua Berry +26 Hunger"
                }
            }

            PetInteraction.PLAY -> {
                isSleeping = false
                if (energy < 14f) {
                    triggeredState = PetActionState.SLEEP
                    durationSec = 2.4f
                    xpGain = 4
                    bubble = "Too sleepy to play! Needs a nap"
                } else {
                    mood = (mood + 18f).coerceIn(MIN_STAT, MAX_STAT)
                    affection = (affection + 9f).coerceIn(MIN_STAT, MAX_STAT)
                    energy = (energy - 12f).coerceIn(MIN_STAT, MAX_STAT)
                    hunger = (hunger - 6f).coerceIn(MIN_STAT, MAX_STAT)
                    cleanliness = (cleanliness - 6f).coerceIn(MIN_STAT, MAX_STAT)
                    xpGain = 20
                    durationSec = 2.8f
                    bubble = "Beach-ball bounce! +18 Mood"
                }
            }

            PetInteraction.NAP -> {
                if (isSleeping) {
                    isSleeping = false
                    triggeredState = PetActionState.WAVE
                    durationSec = 1.8f
                    xpGain = 8
                    bubble = "Woke up refreshed!"
                } else {
                    isSleeping = true
                    energy = (energy + 18f).coerceIn(MIN_STAT, MAX_STAT)
                    mood = (mood + 6f).coerceIn(MIN_STAT, MAX_STAT)
                    triggeredState = PetActionState.SLEEP
                    durationSec = 4.0f
                    xpGain = 10
                    bubble = "Cozy curl nap... +18 Energy"
                }
            }

            PetInteraction.WAVE -> {
                isSleeping = false
                mood = (mood + 8f).coerceIn(MIN_STAT, MAX_STAT)
                affection = (affection + 6f).coerceIn(MIN_STAT, MAX_STAT)
                xpGain = 10
                durationSec = 2.0f
                bubble = "Tentacle wave! Hello!"
            }

            PetInteraction.SPLASH -> {
                isSleeping = false
                if (energy < 10f) {
                    triggeredState = PetActionState.SLEEP
                    durationSec = 2.2f
                    xpGain = 4
                    bubble = "Too tired to splash!"
                } else {
                    cleanliness = (cleanliness + 24f).coerceIn(MIN_STAT, MAX_STAT)
                    mood = (mood + 11f).coerceIn(MIN_STAT, MAX_STAT)
                    energy = (energy - 7f).coerceIn(MIN_STAT, MAX_STAT)
                    affection = (affection + 5f).coerceIn(MIN_STAT, MAX_STAT)
                    xpGain = 15
                    durationSec = 2.2f
                    bubble = "Sparkling Aqua Splash! +24 Clean"
                }
            }

            PetInteraction.CAKE -> {
                isSleeping = false
                hunger = (hunger + 30f).coerceIn(MIN_STAT, MAX_STAT)
                mood = (mood + 14f).coerceIn(MIN_STAT, MAX_STAT)
                xpGain = 18
                durationSec = 2.8f
                bubble = "Freshly baked Bread! +30 Hunger"
            }

            PetInteraction.BED -> {
                if (isSleeping) {
                    isSleeping = false
                    triggeredState = PetActionState.WAVE
                    durationSec = 1.8f
                    xpGain = 8
                    bubble = "Woke up refreshed!"
                } else {
                    isSleeping = true
                    energy = (energy + 25f).coerceIn(MIN_STAT, MAX_STAT)
                    triggeredState = PetActionState.SLEEP
                    durationSec = 3.5f
                    xpGain = 12
                    bubble = "Cozy Straw Bed Nap..."
                }
            }

            PetInteraction.PICK_UP -> {
                isSleeping = false
                triggeredState = PetActionState.PICKED_UP
                affection = (affection + 4f).coerceIn(MIN_STAT, MAX_STAT)
                xpGain = 8
                durationSec = 2.5f
                bubble = "Picked up Gloopie!"
            }

            PetInteraction.INKJET, PetInteraction.JUMP, PetInteraction.BONK -> {
                isSleeping = false
                mood = (mood + 10f).coerceIn(MIN_STAT, MAX_STAT)
                xpGain = 14
                durationSec = 2.4f
                bubble = interaction.label
            }
        }

        // Apply XP & level ups
        var totalXp = synced.xp + xpGain
        var level = synced.level
        var leveledUp = false
        while (totalXp >= xpForNextLevel(level)) {
            totalXp -= xpForNextLevel(level)
            level += 1
            leveledUp = true
        }

        val updated = synced.copy(
            hunger = hunger,
            mood = mood,
            energy = energy,
            affection = affection,
            cleanliness = cleanliness,
            xp = totalXp,
            level = level,
            totalInteractions = synced.totalInteractions + 1,
            isSleeping = isSleeping,
            lastUpdatedEpochMs = nowEpochMs,
        )

        val finalBubble = if (leveledUp) {
            "$bubble • Level Up! Lv.$level"
        } else {
            bubble
        }

        return PetInteractionResult(
            updatedStats = updated,
            triggeredAction = triggeredState,
            actionDurationSec = durationSec,
            reactionBubble = finalBubble,
            leveledUp = leveledUp,
        )
    }

    /**
     * Suggests a short natural autonomous idle action (walk/wave/sleep) when no explicit
     * user interaction is running in Pet World mode.
     */
    fun chooseIdleBehavior(stats: PetStats): PetActionState {
        return when {
            stats.isSleeping || stats.energy < 18f -> PetActionState.SLEEP
            stats.mood > 80f -> PetActionState.WALK
            else -> PetActionState.IDLE
        }
    }

    /**
     * Generates a friendly one-line status badge describing how Gloopie currently feels.
     */
    fun describeMood(stats: PetStats): String {
        return when {
            stats.isSleeping -> "Dozing peacefully..."
            stats.hunger < 25f -> "Hungry — wants an Aqua Berry!"
            stats.energy < 22f -> "Sleepy — ready for a cozy nap"
            stats.cleanliness < 30f -> "Needs a refreshing Aqua Splash!"
            stats.mood >= 85f && stats.affection >= 60f -> "Overjoyed & deeply bonded!"
            stats.mood >= 70f -> "Bouncy and cheerful!"
            else -> "Calm and curious"
        }
    }

    /**
     * Resolves 3D lighting + sky backdrop colors for any [TimeOfDayMode].
     *
     * Note on Filament directional light vectors:
     * `LightManager.Builder.direction(dx, dy, dz)` expects the direction light rays *travel*
     * (so downward sunlight from upper-front-right has a negative `dy` component).
     */
    fun resolveLighting(
        mode: TimeOfDayMode,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    ): SceneLightingProfile {
        val effectiveMode = when (mode) {
            TimeOfDayMode.AUTO_SYSTEM -> when (hourOfDay) {
                in 6..10 -> TimeOfDayMode.MORNING
                in 11..16 -> TimeOfDayMode.AFTERNOON
                in 17..19 -> TimeOfDayMode.GOLDEN_HOUR
                else -> TimeOfDayMode.STARLIGHT_NIGHT
            }
            else -> mode
        }

        fun normalizedDir(x: Float, y: Float, z: Float): FloatArray {
            val len = kotlin.math.sqrt(x * x + y * y + z * z).coerceAtLeast(1e-5f)
            return floatArrayOf(x / len, y / len, z / len)
        }

        return when (effectiveMode) {
            TimeOfDayMode.MORNING -> SceneLightingProfile(
                effectivePeriodLabel = "Morning Breeze",
                sunDirection = normalizedDir(-0.55f, -0.72f, -0.42f),
                sunColorRgb = floatArrayOf(1.0f, 0.96f, 0.90f),
                sunIntensityLux = 95_000f,
                indirectIntensity = 36_000f,
                skyTopColorHex = 0xFF6EC4FF,
                skyBottomColorHex = 0xFFE3F6FF,
                isNight = false,
            )
            TimeOfDayMode.AFTERNOON, TimeOfDayMode.AUTO_SYSTEM -> SceneLightingProfile(
                effectivePeriodLabel = "Bright Daylight",
                sunDirection = normalizedDir(-0.35f, -0.88f, -0.32f),
                sunColorRgb = floatArrayOf(1.0f, 0.99f, 0.97f),
                sunIntensityLux = 110_000f,
                indirectIntensity = 42_000f,
                skyTopColorHex = 0xFF47AFFF,
                skyBottomColorHex = 0xFFC7EEFF,
                isNight = false,
            )
            TimeOfDayMode.GOLDEN_HOUR -> SceneLightingProfile(
                effectivePeriodLabel = "Golden Sunset",
                sunDirection = normalizedDir(0.72f, -0.38f, -0.58f),
                sunColorRgb = floatArrayOf(1.0f, 0.72f, 0.44f),
                sunIntensityLux = 78_000f,
                indirectIntensity = 28_000f,
                skyTopColorHex = 0xFF5D54A4,
                skyBottomColorHex = 0xFFFFAE70,
                isNight = false,
            )
            TimeOfDayMode.STARLIGHT_NIGHT -> {
                val moonAngle = 0.4f
                SceneLightingProfile(
                    effectivePeriodLabel = "Starlight Night",
                    sunDirection = normalizedDir(sin(moonAngle), -0.75f, -cos(moonAngle)),
                    sunColorRgb = floatArrayOf(0.55f, 0.74f, 1.0f),
                    sunIntensityLux = 34_000f,
                    indirectIntensity = 18_000f,
                    skyTopColorHex = 0xFF0E1730,
                    skyBottomColorHex = 0xFF1F355E,
                    isNight = true,
                )
            }
        }
    }
}
