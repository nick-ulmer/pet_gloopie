package com.example.pet_gloopie

import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.model.PalEyeExpression
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.RecordedAudioCue
import com.example.pet_gloopie.model.TimeOfDayMode
import com.example.pet_gloopie.render.FilamentLightingHelper
import com.example.pet_gloopie.render.WavAudioMixer
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetGameEngineTest {

    @Test
    fun elapsedAwakeTimeDecaysHungerAndEnergyWithinBounds() {
        val t0 = 1_000_000L
        val initial = PetStats(
            hunger = 80f,
            mood = 80f,
            energy = 80f,
            cleanliness = 80f,
            isSleeping = false,
            lastUpdatedEpochMs = t0,
        )
        // Advance 4 hours
        val after = PetGameEngine.applyElapsedTime(initial, t0 + 4L * 3_600_000L)
        assertTrue(after.hunger < initial.hunger)
        assertTrue(after.energy < initial.energy)
        assertTrue(after.cleanliness < initial.cleanliness)
        assertTrue(after.hunger >= 0f && after.energy >= 0f)
    }

    @Test
    fun sleepingRecoversEnergyOverTimeAndAutoWakesAtFull() {
        val t0 = 1_000_000L
        val sleepy = PetStats(
            hunger = 70f,
            mood = 60f,
            energy = 40f,
            isSleeping = true,
            lastUpdatedEpochMs = t0,
        )
        // Advance 5 hours (+16/hr = +80 -> clamped to 100, wakes up!)
        val rested = PetGameEngine.applyElapsedTime(sleepy, t0 + 5L * 3_600_000L)
        assertEquals(100f, rested.energy, 0.01f)
        assertFalse(rested.isSleeping)
    }

    @Test
    fun feedInteractionIncreasesHungerAndGrantsXp() {
        val t0 = 5_000_000L
        val hungry = PetStats(hunger = 45f, mood = 60f, energy = 70f, xp = 55, level = 1, lastUpdatedEpochMs = t0)
        val result = PetGameEngine.performInteraction(hungry, PetInteraction.FEED, t0)

        assertTrue(result.updatedStats.hunger > 45f)
        assertEquals(PetActionState.EAT, result.triggeredAction)
        // 55 + 16 XP >= 60 threshold for level 1 -> levels up to 2!
        assertTrue(result.leveledUp)
        assertEquals(2, result.updatedStats.level)
    }

    @Test
    fun playRefusesWhenEnergyTooLow() {
        val t0 = 5_000_000L
        val exhausted = PetStats(energy = 8f, lastUpdatedEpochMs = t0)
        val result = PetGameEngine.performInteraction(exhausted, PetInteraction.PLAY, t0)
        assertEquals(PetActionState.SLEEP, result.triggeredAction)
    }

    @Test
    fun lightingResolvesDistinctDayAndNightProfiles() {
        val day = PetGameEngine.resolveLighting(TimeOfDayMode.AUTO_SYSTEM, hourOfDay = 13)
        val night = PetGameEngine.resolveLighting(TimeOfDayMode.AUTO_SYSTEM, hourOfDay = 23)

        assertFalse(day.isNight)
        assertTrue(night.isNight)
        assertTrue(day.sunIntensityLux > night.sunIntensityLux)
    }

    @Test
    fun napAndSplashExposeCushionAndSpongeProps() {
        assertEquals("placeholders/prop_cushion_placeholder.glb", PetInteraction.NAP.propAssetPath)
        assertEquals("placeholders/prop_sponge_placeholder.glb", PetInteraction.SPLASH.propAssetPath)

        val t0 = 5_000_000L
        val dirty = PetStats(cleanliness = 50f, mood = 60f, energy = 75f, lastUpdatedEpochMs = t0)
        val splashResult = PetGameEngine.performInteraction(dirty, PetInteraction.SPLASH, t0)
        assertEquals(PetActionState.SPLASH, splashResult.triggeredAction)
        assertTrue(splashResult.updatedStats.cleanliness > 50f)
    }

    @Test
    fun lashMaskingMatchesUserRulesAndPickUpUsesTearyEyes() {
        assertFalse(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.HAPPY))
        assertFalse(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.WINK))
        assertFalse(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.DIZZY))

        assertTrue(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.SLEEPY))
        assertTrue(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.TEARY))
        assertTrue(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.NORMAL))
        assertTrue(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.CALM))
        assertTrue(FilamentLightingHelper.shouldShowBrows(PalEyeExpression.FIERCE))

        assertEquals(
            PalEyeExpression.TEARY,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.PICKED_UP,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = true,
                clockSec = 1.0f,
            ),
        )
        assertEquals("Bread", PetInteraction.CAKE.label)
        assertEquals("Fierce", PalEyeExpression.FIERCE.label)
        assertEquals("Bored", PalEyeExpression.CALM.label)

        // Pool bathing uses Happy eyes; InkJet / Fierce skills use Fierce eyes
        assertEquals(
            PalEyeExpression.HAPPY,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.SPLASH,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = false,
                clockSec = 1.0f,
            ),
        )
        assertEquals(
            PalEyeExpression.FIERCE,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.ATTACK,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = false,
                clockSec = 1.0f,
            ),
        )
        assertEquals(
            PalEyeExpression.CALM,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.IDLE,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = false,
                clockSec = 1.0f,
                moodStat = 20f,
                energyStat = 80f,
            ),
        )
        // Low energy while awake uses half-lidded CALM (not shut SLEEPY), reserving shut eyes for SLEEP & blinks
        assertEquals(
            PalEyeExpression.CALM,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.IDLE,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = false,
                clockSec = 1.0f,
                moodStat = 85f,
                energyStat = 15f,
            ),
        )
        assertEquals(
            PalEyeExpression.SLEEPY,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.SLEEP,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = false,
                clockSec = 1.0f,
                energyStat = 15f,
            ),
        )
        assertEquals(
            PalEyeExpression.SLEEPY,
            FilamentLightingHelper.resolveEffectiveEyeExpression(
                actionState = PetActionState.IDLE,
                overrideExpression = PalEyeExpression.AUTO,
                autoBlinkEnabled = true,
                clockSec = 3.85f,
                energyStat = 85f,
            ),
        )
    }

    @Test
    fun firstPersonDefaultWalkSpeedIncreased() {
        val nav = com.example.pet_gloopie.render.WorldNavigationController()
        assertTrue(com.example.pet_gloopie.render.WorldNavigationController.BASE_PLAYER_WALK_SPEED_MPS >= 2.0f)
        val startZ = nav.playerZ
        nav.moveInputY = 1.0f
        nav.step(1.0f, com.example.pet_gloopie.model.CameraNavMode.FIRST_PERSON)
        assertTrue(kotlin.math.abs(nav.playerZ - startZ) >= 2.0f)
    }

    @Test
    fun wavAudioMixerParsesResamplesAndMixesTimedSfx() {
        val wavFile = listOf(
            File("src/main/assets/placeholders/sfx_eat.wav"),
            File("app/src/main/assets/placeholders/sfx_eat.wav"),
        ).firstOrNull { it.isFile } ?: return

        val pcm = WavAudioMixer.mixCuesToPcm16Le(
            durationSec = 1.0f,
            cues = listOf(RecordedAudioCue(0.25f, "placeholders/sfx_eat.wav")),
        ) { wavFile.readBytes() }

        assertEquals(WavAudioMixer.TARGET_SAMPLE_RATE * 2, pcm.size)
        // Before 0.25s cue should remain silent; right after 0.25s should contain non-zero signal
        var earlyNonZero = 0
        var cueNonZero = 0
        for (sIdx in 0 until 8000) {
            if (pcm[sIdx * 2] != 0.toByte() || pcm[sIdx * 2 + 1] != 0.toByte()) earlyNonZero++
        }
        for (sIdx in 12500 until 20000) {
            if (pcm[sIdx * 2] != 0.toByte() || pcm[sIdx * 2 + 1] != 0.toByte()) cueNonZero++
        }
        assertEquals(0, earlyNonZero)
        assertTrue("Expected mixed WAV samples after cue timestamp", cueNonZero > 500)
    }
}
