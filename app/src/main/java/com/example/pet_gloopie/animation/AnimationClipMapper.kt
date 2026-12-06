package com.example.pet_gloopie.animation

import com.example.pet_gloopie.model.AnimationClipInfo
import com.example.pet_gloopie.model.PetActionState
import java.util.Locale

/**
 * Dynamically discovers and categorizes skeletal animations from any loaded `.glb`.
 *
 * Why this class exists:
 * - Neither real Palworld FModel/Blender exports (`OctopusGirl` / Primo) nor arbitrary user-imported
 *   `.glb` files share guaranteed animation clip names.
 * - Hardcoding clip index `0` or `"Walk"` breaks when clips are named e.g. `AS_OctopusGirl_Walk`,
 *   `Walk_Primo`, `AM_Sleep_Loop`, or `Anim_03`.
 * - This mapper inspects every discovered clip name at runtime, classifies it via weighted
 *   keyword matching, suggests sensible loop defaults (critical in Filament/glTF just like Godot),
 *   and allows manual user overrides per Pal ID.
 */
object AnimationClipMapper {

    /**
     * Ordered keyword rules mapping lowercase substring tokens to semantic [PetActionState]s.
     * Earlier entries and longer token matches carry higher priority.
     */
    private val stateKeywords: Map<PetActionState, List<String>> = mapOf(
        PetActionState.IDLE to listOf(
            "idle", "rest02", "rest01", "stand", "wait", "rest_idle", "breath", "hover", "float"
        ),
        PetActionState.WALK to listOf(
            "walk", "run", "jog", "move", "locomotion", "swim", "glide", "trot", "sprint",
            "transport", "carrying"
        ),
        PetActionState.EAT to listOf(
            "eat", "feed", "munch", "snack", "chomp", "drink", "hungry", "bite"
        ),
        PetActionState.SLEEP to listOf(
            "sleeploop", "sleep_loop", "sleep", "nap", "curl", "sleepy", "spa", "slumber", "doze",
            "lie", "tired", "rest"
        ),
        PetActionState.HAPPY to listOf(
            "petting", "pet", "happy", "joy", "jump", "cheer", "celebrate", "love", "heart",
            "excited", "handiwork"
        ),
        PetActionState.PLAY to listOf(
            "play", "dance", "jumploop", "commonwork", "spin", "bounce", "twirl",
            "fun", "ball", "nearskill", "gunner"
        ),
        PetActionState.WAVE to listOf(
            "wave", "encount", "greet", "hello", "hi", "emote", "nod", "bow"
        ),
        PetActionState.SPLASH to listOf(
            "watering", "spa", "splash", "bubble", "water", "aqua"
        ),
        PetActionState.ATTACK to listOf(
            "inkjet_loop", "inkjet", "attack", "farskill", "skill", "burst", "cast", "damage"
        ),
        PetActionState.PICKED_UP to listOf(
            "fishingcaught", "carrying_start", "carrying", "transport"
        ),
    )

    /**
     * Keywords indicating an animation is continuous and should default to looping when inspected.
     */
    private val loopKeywords = listOf(
        "idle", "walk", "run", "jog", "swim", "sleep", "nap", "curl", "sleepy", "spa",
        "drift", "breath", "hover", "float", "loop", "wait", "stand", "commonwork",
        "transport", "fishingcaught", "carrying"
    )

    private val nonLoopSuffixTokens = listOf("start", "end")

    /**
     * Builds rich [AnimationClipInfo] metadata for all clips exposed by a `.glb` animator.
     */
    fun buildClipCatalog(
        clipNames: List<String>,
        durationsSeconds: List<Float>,
    ): List<AnimationClipInfo> {
        return clipNames.mapIndexed { index, rawName ->
            val safeName = rawName.ifBlank { "Clip_${index + 1}" }
            val duration = durationsSeconds.getOrElse(index) { 1.0f }.coerceAtLeast(0.05f)
            AnimationClipInfo(
                index = index,
                name = safeName,
                durationSeconds = duration,
                suggestedState = classifyClipName(safeName),
                loopByDefault = shouldLoopByDefault(safeName),
            )
        }
    }

    /**
     * Classifies a raw clip name into the most plausible [PetActionState], or null if unrecognized.
     */
    fun classifyClipName(clipName: String): PetActionState? {
        var bestState: PetActionState? = null
        var bestScore = 0

        for (state in stateKeywords.keys) {
            val score = scoreClipForState(clipName, state)
            if (score > bestScore) {
                bestScore = score
                bestState = state
            }
        }
        return bestState
    }

    private fun scoreClipForState(clipName: String, state: PetActionState): Int {
        val normalized = clipName.lowercase(Locale.ROOT)
        val tokens = stateKeywords[state] ?: return 0
        var bestScore = 0
        for ((tokenOrder, token) in tokens.withIndex()) {
            if (normalized.contains(token)) {
                val priorityWeight = (25 - tokenOrder).coerceAtLeast(1) * 20
                val lengthBonus = token.length * 4
                val exactBonus = if (normalized == token) 60 else 0
                bestScore = maxOf(bestScore, priorityWeight + lengthBonus + exactBonus)
            }
        }
        if (bestScore > 0 && nonLoopSuffixTokens.any { normalized.contains(it) }) {
            // Prefer primary/loop clips (e.g. SleepLoop, FarSkill_Action) over Start/End transitions
            bestScore = (bestScore - 40).coerceAtLeast(1)
        }
        return bestScore
    }

    /**
     * Determines whether a clip should default to looping playback in the Viewer.
     */
    fun shouldLoopByDefault(clipName: String): Boolean {
        val normalized = clipName.lowercase(Locale.ROOT)
        if (nonLoopSuffixTokens.any { normalized.contains(it) }) return false
        return loopKeywords.any { normalized.contains(it) }
    }

    /**
     * Resolves which clip index should play for a requested [PetActionState].
     *
     * Resolution order:
     * 1. Explicit user override for `(palId, targetState)` if valid in [clips].
     * 2. Best keyword-matched clip in [clips].
     * 3. Graceful fallback: `HAPPY`/`PLAY`/`WAVE`/`SPLASH` fall back to each other or `IDLE`
     *    before finally defaulting to clip `0` if the model has at least one clip.
     */
    fun resolveClipIndexForState(
        clips: List<AnimationClipInfo>,
        targetState: PetActionState,
        manualOverrides: Map<PetActionState, String> = emptyMap(),
    ): Int? {
        if (clips.isEmpty()) return null

        // 1. User manual binding by exact clip name
        val overrideName = manualOverrides[targetState]
        if (overrideName != null) {
            val matchedOverride = clips.firstOrNull { it.name == overrideName }
            if (matchedOverride != null) return matchedOverride.index
        }

        // 2. Highest-scoring direct keyword classification match (e.g. SleepLoop beats SleepEnd)
        val directMatch = clips
            .filter { it.suggestedState == targetState }
            .maxByOrNull { scoreClipForState(it.name, targetState) }
        if (directMatch != null) return directMatch.index

        // 3. Semantic fallback chain so interactions still animate lively clips on partial rigs
        val fallbacks: List<PetActionState> = when (targetState) {
            PetActionState.HAPPY -> listOf(PetActionState.PLAY, PetActionState.WAVE, PetActionState.IDLE)
            PetActionState.PLAY -> listOf(PetActionState.HAPPY, PetActionState.SPLASH, PetActionState.WALK, PetActionState.IDLE)
            PetActionState.WAVE -> listOf(PetActionState.HAPPY, PetActionState.IDLE)
            PetActionState.SPLASH -> listOf(PetActionState.PLAY, PetActionState.HAPPY, PetActionState.IDLE)
            PetActionState.ATTACK -> listOf(PetActionState.SPLASH, PetActionState.PLAY, PetActionState.IDLE)
            PetActionState.EAT -> listOf(PetActionState.HAPPY, PetActionState.IDLE)
            PetActionState.SLEEP -> listOf(PetActionState.IDLE)
            PetActionState.WALK -> listOf(PetActionState.IDLE)
            PetActionState.IDLE -> listOf(PetActionState.WALK)
            PetActionState.PICKED_UP -> listOf(PetActionState.IDLE)
        }

        for (candidate in fallbacks) {
            val found = clips.firstOrNull { it.suggestedState == candidate }
            if (found != null) return found.index
        }

        return clips.first().index
    }
}
