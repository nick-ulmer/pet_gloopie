package com.example.pet_gloopie

import com.example.pet_gloopie.game.PetGameEngine
import com.example.pet_gloopie.model.PetActionState
import com.example.pet_gloopie.model.PetInteraction
import com.example.pet_gloopie.model.PetStats
import com.example.pet_gloopie.model.TimeOfDayMode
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
}
